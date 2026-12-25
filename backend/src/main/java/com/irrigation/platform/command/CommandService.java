package com.irrigation.platform.command;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.irrigation.platform.command.CommandDtos.CommandSummary;
import com.irrigation.platform.command.CommandDtos.IssueCommandRequest;
import com.irrigation.platform.common.DomainException;
import com.irrigation.platform.config.ConfigValidationService;
import com.irrigation.platform.config.DeviceConfigEntity;
import com.irrigation.platform.config.DeviceConfigRepository;
import com.irrigation.platform.device.DeviceEntity;
import com.irrigation.platform.device.DeviceRepository;
import com.irrigation.platform.device.DeviceService;
import com.irrigation.platform.integration.DeviceLanClient;
import com.irrigation.platform.integration.DeviceLanClient.Connection;
import com.irrigation.platform.integration.DeviceLanClient.Reply;
import com.irrigation.platform.integration.IntegrationDtos.AckOutcome;
import com.irrigation.platform.integration.IntegrationDtos.CommandAckRequest;
import com.irrigation.platform.integration.IntegrationDtos.PendingCommandDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class CommandService {

    private static final DateTimeFormatter LOCAL_ISO_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final List<CommandStatus> ACTIVE_STATUSES =
            List.of(CommandStatus.PENDING, CommandStatus.DELIVERED);

    private final DeviceCommandRepository commandRepository;
    private final DeviceConfigRepository configRepository;
    private final DeviceRepository deviceRepository;
    private final DeviceService deviceService;
    private final DeviceLanClient lanClient;
    private final ObjectMapper objectMapper;
    private final int defaultTtlSeconds;
    private final int maxTtlSeconds;

    public CommandService(
            DeviceCommandRepository commandRepository,
            DeviceConfigRepository configRepository,
            DeviceRepository deviceRepository,
            DeviceService deviceService,
            DeviceLanClient lanClient,
            ObjectMapper objectMapper,
            @Value("${irrigation.command.default-ttl-seconds:60}") int defaultTtlSeconds,
            @Value("${irrigation.command.max-ttl-seconds:300}") int maxTtlSeconds
    ) {
        this.commandRepository = commandRepository;
        this.configRepository = configRepository;
        this.deviceRepository = deviceRepository;
        this.deviceService = deviceService;
        this.lanClient = lanClient;
        this.objectMapper = objectMapper;
        this.defaultTtlSeconds = defaultTtlSeconds;
        this.maxTtlSeconds = maxTtlSeconds;
    }

    @Transactional(readOnly = true)
    public List<CommandSummary> listRecentCommands(String deviceId) {
        DeviceEntity device = deviceService.requireByDeviceId(deviceId);
        return commandRepository.findTop25ByDeviceOrderByCreatedAtDesc(device).stream()
                .map(this::toSummary)
                .toList();
    }

    @Transactional
    public CommandSummary issueCommand(String deviceId, IssueCommandRequest request) {
        DeviceEntity device = deviceService.requireByDeviceIdForUpdate(deviceId);

        if (request.idempotencyKey() != null && !request.idempotencyKey().isBlank()) {
            Optional<DeviceCommandEntity> existing = commandRepository.findByDeviceAndIdempotencyKey(
                    device,
                    request.idempotencyKey().trim()
            );
            if (existing.isPresent()) {
                return toSummary(existing.get());
            }
        }

        int ttlSeconds = request.ttlSeconds() != null ? request.ttlSeconds() : defaultTtlSeconds;
        if (ttlSeconds < 10 || ttlSeconds > maxTtlSeconds) {
            throw new DomainException(HttpStatus.BAD_REQUEST, "ttlSeconds must be between 10 and " + maxTtlSeconds);
        }

        List<DeviceCommandEntity> active = request.type() == CommandType.SYNC_RTC
                ? List.of()
                : commandRepository.findActiveForDelivery(device, ACTIVE_STATUSES, Instant.now());
        boolean waitingForValveCommand = request.type() == CommandType.OPEN_VALVE
                && active.stream().anyMatch(cmd -> cmd.getCommandType() != CommandType.SYNC_RTC);
        Optional<Connection> connection = waitingForValveCommand ? Optional.empty() : lanClient.connect(device);

        Map<String, Object> payloadMap = new LinkedHashMap<>();
        validateAndPopulatePayload(device, request, payloadMap, connection.isPresent());

        DeviceCommandEntity cmd = new DeviceCommandEntity();
        cmd.setCommandId(UUID.randomUUID());
        cmd.setDevice(device);
        cmd.setCommandType(request.type());
        cmd.setPayloadJson(writeJson(payloadMap));
        cmd.setStatus(CommandStatus.PENDING);
        if (request.idempotencyKey() != null && !request.idempotencyKey().isBlank()) {
            cmd.setIdempotencyKey(request.idempotencyKey().trim());
        }
        cmd.setExpiresAt(Instant.now().plusSeconds(ttlSeconds));

        if (request.type() == CommandType.CLOSE_VALVE) {
            // A queued start must not reopen the valve after this stop.
            for (DeviceCommandEntity earlier : active) {
                if (earlier.getCommandType() == CommandType.OPEN_VALVE) {
                    recordAcknowledgement(device, earlier, new CommandAckRequest(
                            AckOutcome.REJECTED, "Superseded by a stop command", null, null));
                }
            }
        }

        cmd = commandRepository.save(cmd);
        if (connection.isPresent()) {
            tryLanDelivery(device, cmd, connection.get());
        }
        return toSummary(cmd);
    }

    private void tryLanDelivery(DeviceEntity device, DeviceCommandEntity cmd, Connection connection) {
        Reply reply = switch (cmd.getCommandType()) {
            case OPEN_VALVE -> connection.send("POST", "/api/valve/open", cmd.getPayloadJson());
            case CLOSE_VALVE -> connection.send("POST", "/api/valve/close", null);
            case SYNC_RTC -> connection.send("PUT", "/api/rtc", writeJson(Map.of(
                    "dateTime", LOCAL_ISO_FORMAT.format(Instant.now().atZone(ZoneId.of(device.getTimezone()))))));
        };

        if (reply.rejected()) {
            cmd.setDeliveredAt(Instant.now());
            recordAcknowledgement(device, cmd, new CommandAckRequest(
                    AckOutcome.REJECTED, reply.message(), null, null));
            return;
        }
        if (reply.statusCode() == 500 && "ERROR".equals(reply.body().path("status").asText())) {
            cmd.setDeliveredAt(Instant.now());
            recordAcknowledgement(device, cmd, new CommandAckRequest(
                    AckOutcome.FAILED, reply.message(), null, null));
            return;
        }
        if (reply.successful()) {
            Boolean valveOpen = switch (cmd.getCommandType()) {
                case OPEN_VALVE -> true;
                case CLOSE_VALVE -> false;
                case SYNC_RTC -> null;
            };
            if (cmd.getCommandType() == CommandType.OPEN_VALVE) {
                int duration = reply.body().path("durationSeconds").asInt();
                device.setWateringMode("MANUAL");
                device.setActiveScheduleId(null);
                device.setWateringDurationSeconds(duration);
                device.setWateringElapsedSeconds(0);
                device.setWateringRemainingSeconds(duration);
            }
            cmd.setDeliveredAt(Instant.now());
            device.setLastSeenAt(cmd.getDeliveredAt());
            recordAcknowledgement(device, cmd, new CommandAckRequest(
                    AckOutcome.ACKED, reply.message(), valveOpen, reply.body().path("dateTime").asText(null)));
            return;
        }
        if (cmd.getCommandType() == CommandType.OPEN_VALVE && reply.mayHaveExecuted()
                && reply.statusCode() != 404 && reply.statusCode() != 405) {
            // The LAN endpoint has no command ID, so retrying could start a second watering cycle.
            recordAcknowledgement(device, cmd, new CommandAckRequest(
                    AckOutcome.FAILED, "ESP32 did not confirm whether watering started", null, null));
        }
    }

    @Transactional
    public List<PendingCommandDto> fetchActiveForDelivery(DeviceEntity device, Instant now) {
        commandRepository.markExpiredCommands(ACTIVE_STATUSES, now);
        List<DeviceCommandEntity> active = commandRepository.findActiveForDelivery(device, ACTIVE_STATUSES, now);

        return active.stream().map(cmd -> {
            if (cmd.getStatus() == CommandStatus.PENDING) {
                cmd.setStatus(CommandStatus.DELIVERED);
                cmd.setDeliveredAt(now);
                commandRepository.save(cmd);
            }
            Integer duration = extractDuration(cmd);
            String syncDateTime = cmd.getCommandType() == CommandType.SYNC_RTC
                    ? LOCAL_ISO_FORMAT.format(now.atZone(ZoneId.of(device.getTimezone())))
                    : null;
            return new PendingCommandDto(
                    cmd.getCommandId(),
                    cmd.getCommandType(),
                    duration,
                    syncDateTime,
                    cmd.getExpiresAt()
            );
        }).toList();
    }

    @Transactional
    public void acknowledgeCommand(DeviceEntity device, UUID commandId, CommandAckRequest ack) {
        DeviceCommandEntity cmd = commandRepository.findByCommandId(commandId)
                .orElseThrow(() -> new DomainException(HttpStatus.NOT_FOUND, "Command not found: " + commandId));

        if (!cmd.getDevice().getId().equals(device.getId())) {
            throw new DomainException(HttpStatus.FORBIDDEN, "Command does not belong to this device");
        }

        if (cmd.getStatus() == CommandStatus.ACKED
                || cmd.getStatus() == CommandStatus.REJECTED
                || cmd.getStatus() == CommandStatus.FAILED
                || cmd.getStatus() == CommandStatus.EXPIRED) {
            return;
        }

        recordAcknowledgement(device, cmd, ack);
    }

    private void recordAcknowledgement(DeviceEntity device, DeviceCommandEntity cmd, CommandAckRequest ack) {
        CommandStatus nextStatus = switch (ack.status()) {
            case ACKED -> CommandStatus.ACKED;
            case REJECTED -> CommandStatus.REJECTED;
            case FAILED -> CommandStatus.FAILED;
        };

        cmd.setStatus(nextStatus);
        cmd.setAckedAt(Instant.now());
        cmd.setResultMessage(truncate(ack.message(), 255));
        commandRepository.save(cmd);

        if (ack.valveCommandedOpen() != null) {
            device.setValveCommandedOpen(ack.valveCommandedOpen());
            if (!ack.valveCommandedOpen()) {
                device.setWateringMode("NONE");
                device.setActiveScheduleId(null);
                device.setWateringDurationSeconds(0);
                device.setWateringElapsedSeconds(0);
                device.setWateringRemainingSeconds(0);
            }
            deviceRepository.save(device);
        }
        if (ack.rtcDateTime() != null && !ack.rtcDateTime().isBlank()) {
            device.setRtcDateTime(ack.rtcDateTime());
            device.setRtcTimeValid(true);
            device.setRtcAvailable(true);
            deviceRepository.save(device);
        }
    }

    @Transactional
    public int expireStaleCommands(Instant now) {
        return commandRepository.markExpiredCommands(ACTIVE_STATUSES, now);
    }

    private void validateAndPopulatePayload(
            DeviceEntity device,
            IssueCommandRequest request,
            Map<String, Object> payloadMap,
            boolean hasLanConnection
    ) {
        switch (request.type()) {
            case OPEN_VALVE -> {
                if (request.durationSeconds() == null) {
                    throw new DomainException(HttpStatus.BAD_REQUEST, "durationSeconds is required for OPEN_VALVE");
                }
                int maxDuration = configRepository.findTopByDeviceOrderByConfigVersionDesc(device)
                        .map(DeviceConfigEntity::getMaxWateringDurationSeconds)
                        .orElse(ConfigValidationService.MAX_DURATION_SECONDS);
                if (request.durationSeconds() < 1 || request.durationSeconds() > maxDuration) {
                    throw new DomainException(
                            HttpStatus.BAD_REQUEST,
                            "durationSeconds must be between 1 and " + maxDuration
                    );
                }
                if (!hasLanConnection && device.getDesiredConfigVersion() > 0
                        && !device.isDesiredEnabled() && !device.isAppliedEnabled()) {
                    throw new DomainException(HttpStatus.CONFLICT, "Watering is disabled for device " + device.getDeviceId());
                }
                if (!hasLanConnection && device.getLastSeenAt() != null && !device.isRtcTimeValid()) {
                    throw new DomainException(HttpStatus.CONFLICT, "Device RTC time is invalid or unavailable; sync RTC first");
                }
                if (!hasLanConnection && device.isValveCommandedOpen()) {
                    throw new DomainException(HttpStatus.CONFLICT, "Watering already in progress");
                }
                payloadMap.put("durationSeconds", request.durationSeconds());
            }
            case CLOSE_VALVE -> {
                // Always allowed as idempotent safety stop
            }
            case SYNC_RTC -> {
                if (device.isValveCommandedOpen()) {
                    throw new DomainException(HttpStatus.CONFLICT, "Cannot sync RTC while watering is active");
                }
            }
        }
    }

    private Integer extractDuration(DeviceCommandEntity cmd) {
        try {
            JsonNode node = objectMapper.readTree(cmd.getPayloadJson());
            return node.hasNonNull("durationSeconds") ? node.get("durationSeconds").asInt() : null;
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    private String writeJson(Map<String, Object> map) {
        try {
            return objectMapper.writeValueAsString(map);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize command payload", ex);
        }
    }

    private CommandSummary toSummary(DeviceCommandEntity cmd) {
        return new CommandSummary(
                cmd.getCommandId(),
                cmd.getDevice().getDeviceId(),
                cmd.getCommandType(),
                extractDuration(cmd),
                cmd.getStatus(),
                cmd.getExpiresAt(),
                cmd.getDeliveredAt(),
                cmd.getAckedAt(),
                // The dashboard displays the result in an HTML table.
                cmd.getResultMessage() == null ? null : HtmlUtils.htmlEscape(cmd.getResultMessage()),
                cmd.getCreatedAt()
        );
    }

    private static String truncate(String val, int max) {
        if (val == null) {
            return null;
        }
        return val.length() <= max ? val : val.substring(0, max);
    }
}
