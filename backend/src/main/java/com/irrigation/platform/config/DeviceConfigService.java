package com.irrigation.platform.config;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.irrigation.platform.config.ConfigDtos.DeviceConfigResponse;
import com.irrigation.platform.config.ConfigDtos.EspConfigPayload;
import com.irrigation.platform.config.ConfigDtos.ScheduleDto;
import com.irrigation.platform.config.ConfigDtos.UpdateDeviceConfigRequest;
import com.irrigation.platform.device.DeviceEntity;
import com.irrigation.platform.device.DeviceRepository;
import com.irrigation.platform.device.DeviceService;
import com.irrigation.platform.integration.DeviceLanClient;
import com.irrigation.platform.integration.DeviceLanClient.Connection;
import com.irrigation.platform.integration.DeviceLanClient.Reply;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

@Service
public class DeviceConfigService {

    private static final TypeReference<List<ScheduleDto>> PLANNED_SCHEDULES = new TypeReference<>() {};
    private static final Comparator<ScheduleDto> BY_SCHEDULE_ID = Comparator.comparingInt(ScheduleDto::id);

    private final DeviceService deviceService;
    private final DeviceLanClient lanClient;
    private final DeviceRepository deviceRepository;
    private final DeviceConfigRepository configRepository;
    private final ConfigValidationService validationService;
    private final ObjectMapper objectMapper;

    public DeviceConfigService(
            DeviceService deviceService,
            DeviceLanClient lanClient,
            DeviceRepository deviceRepository,
            DeviceConfigRepository configRepository,
            ConfigValidationService validationService,
            ObjectMapper objectMapper
    ) {
        this.deviceService = deviceService;
        this.lanClient = lanClient;
        this.deviceRepository = deviceRepository;
        this.configRepository = configRepository;
        this.validationService = validationService;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public DeviceConfigResponse getLatestConfig(String deviceId) {
        DeviceEntity device = deviceService.requireByDeviceId(deviceId);
        DeviceConfigEntity latest = configRepository.findTopByDeviceOrderByConfigVersionDesc(device).orElse(null);
        return toResponse(device, latest, readPlannedSchedules(device));
    }

    @Transactional
    public DeviceConfigResponse saveDesiredConfig(String deviceId, UpdateDeviceConfigRequest request) {
        DeviceEntity device = deviceService.requireByDeviceIdForUpdate(deviceId);
        Optional<Connection> connection = lanClient.connect(device);
        int configuredLimit = request.maxWateringDurationSeconds();
        validationService.validate(request);

        DeviceConfigEntity latest = configRepository.findTopByDeviceOrderByConfigVersionDesc(device).orElse(null);
        DeviceConfigResponse previous = toResponse(device, latest, List.of());
        List<ScheduleDto> previousPlans = readPlannedSchedules(device);
        List<ScheduleDto> plans = request.schedules().stream()
                .filter(schedule -> ConfigValidationService.isPlanOnly(schedule, configuredLimit))
                .sorted(BY_SCHEDULE_ID)
                .toList();
        List<ScheduleDto> controllerSchedules = request.schedules().stream()
                .filter(schedule -> !ConfigValidationService.isPlanOnly(schedule, configuredLimit))
                .sorted(BY_SCHEDULE_ID)
                .toList();
        if (!plans.equals(previousPlans)) {
            storePlannedSchedules(device, plans);
        }
        boolean controllerConfigChanged = request.enabled() != previous.enabled()
                || configuredLimit != previous.maxWateringDurationSeconds()
                || request.heartbeatIntervalSeconds() != previous.heartbeatIntervalSeconds()
                || !controllerSchedules.equals(previous.schedules());

        // A planner-only edit never sends or queues a new controller configuration.
        if (!controllerConfigChanged && (!plans.isEmpty() || !previousPlans.isEmpty())) {
            return toResponse(device, latest, plans);
        }
        int nextVersion = Math.max(device.getDesiredConfigVersion(), device.getAppliedConfigVersion()) + 1;
        String espJson = validationService.buildEspJson(device.getDeviceId(), nextVersion, request);

        DeviceConfigEntity config = new DeviceConfigEntity();
        config.setDevice(device);
        config.setConfigVersion(nextVersion);
        config.setEnabled(request.enabled());
        config.setMaxWateringDurationSeconds(configuredLimit);
        config.setHeartbeatIntervalSeconds(request.heartbeatIntervalSeconds());
        config.setRawEspJson(espJson);
        config.setSyncStatus(ConfigSyncStatus.PENDING);

        for (ScheduleDto item : controllerSchedules) {
            WateringScheduleEntity schedule = new WateringScheduleEntity();
            schedule.setScheduleId(item.id());
            schedule.setStartTime(item.startTime());
            schedule.setDurationSeconds(item.durationSeconds());
            schedule.setEnabled(item.enabled());
            config.addSchedule(schedule);
        }

        config = configRepository.save(config);

        device.setDesiredConfigVersion(nextVersion);
        device.setDesiredEnabled(request.enabled());
        device.setHeartbeatIntervalSeconds(request.heartbeatIntervalSeconds());
        deviceRepository.save(device);

        if (connection.isPresent()) {
            Reply reply = connection.get().send("PUT", "/api/config", espJson);
            if (reply.successful() && reply.body().path("configVersion").asInt() == nextVersion) {
                updateSyncStatus(config, true, null);
                device.setAppliedConfigVersion(nextVersion);
                device.setAppliedEnabled(config.isEnabled());
                device.setLastSeenAt(config.getAppliedAt());
            } else if (reply.rejected() || (reply.statusCode() == 500
                    && "ERROR".equals(reply.body().path("status").asText()))) {
                updateSyncStatus(config, false, reply.message());
            }
        }

        return toResponse(device, config, plans);
    }

    @Transactional
    public Optional<EspConfigPayload> resolvePendingConfigForDevice(DeviceEntity device, int deviceAppliedVersion) {
        if (device.getDesiredConfigVersion() <= deviceAppliedVersion) {
            return Optional.empty();
        }
        Optional<DeviceConfigEntity> desiredOpt = configRepository.findByDeviceAndConfigVersion(
                device,
                device.getDesiredConfigVersion()
        );
        if (desiredOpt.isEmpty()) {
            return Optional.empty();
        }
        DeviceConfigEntity desired = desiredOpt.get();
        if (desired.getSyncStatus() == ConfigSyncStatus.REJECTED) {
            return Optional.empty();
        }
        try {
            return Optional.of(objectMapper.readValue(desired.getRawEspJson(), EspConfigPayload.class));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Corrupt stored ESP JSON for version " + desired.getConfigVersion(), ex);
        }
    }

    @Transactional
    public void recordConfigSyncResult(DeviceEntity device, int version, boolean applied, String error) {
        configRepository.findByDeviceAndConfigVersion(device, version)
                .ifPresent(cfg -> updateSyncStatus(cfg, applied, error));
    }

    private void updateSyncStatus(DeviceConfigEntity config, boolean applied, String error) {
        if (config.getSyncStatus() == ConfigSyncStatus.APPLIED) {
            return;
        }
        if (applied) {
            config.setSyncStatus(ConfigSyncStatus.APPLIED);
            config.setSyncError(null);
            config.setAppliedAt(Instant.now());
        } else {
            String message = error != null ? error : "Rejected by device";
            config.setSyncStatus(ConfigSyncStatus.REJECTED);
            config.setSyncError(message.substring(0, Math.min(message.length(), 255)));
        }
    }

    @Transactional
    public void markVersionAppliedIfPending(DeviceEntity device, int appliedVersion) {
        if (appliedVersion <= 0) {
            return;
        }
        configRepository.findByDeviceAndConfigVersion(device, appliedVersion).ifPresent(cfg -> {
            if (cfg.getSyncStatus() == ConfigSyncStatus.PENDING) {
                updateSyncStatus(cfg, true, null);
            }
        });
    }

    private List<ScheduleDto> readPlannedSchedules(DeviceEntity device) {
        if (device.getPlannedSchedulesJson() == null) {
            return List.of();
        }
        try {
            return objectMapper.readValue(device.getPlannedSchedulesJson(), PLANNED_SCHEDULES);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Corrupt planned schedules for " + device.getDeviceId(), ex);
        }
    }

    private void storePlannedSchedules(DeviceEntity device, List<ScheduleDto> plans) {
        try {
            device.setPlannedSchedulesJson(plans.isEmpty() ? null : objectMapper.writeValueAsString(plans));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to store planned schedules", ex);
        }
    }

    private static DeviceConfigResponse toResponse(DeviceEntity device, DeviceConfigEntity cfg, List<ScheduleDto> plans) {
        if (cfg == null) {
            return new DeviceConfigResponse(
                    device.getDeviceId(),
                    device.getDesiredConfigVersion(),
                    device.getAppliedConfigVersion(),
                    device.isDesiredEnabled(),
                    ConfigValidationService.MAX_DURATION_SECONDS,
                    device.getHeartbeatIntervalSeconds(),
                    ConfigSyncStatus.PENDING,
                    null,
                    null,
                    null,
                    plans
            );
        }
        Stream<ScheduleDto> daily = cfg.getSchedules().stream()
                .map(s -> new ScheduleDto(s.getScheduleId(), s.getStartTime(), s.getDurationSeconds(), s.isEnabled()));
        return new DeviceConfigResponse(
                device.getDeviceId(),
                cfg.getConfigVersion(),
                device.getAppliedConfigVersion(),
                cfg.isEnabled(),
                cfg.getMaxWateringDurationSeconds(),
                cfg.getHeartbeatIntervalSeconds(),
                cfg.getSyncStatus(),
                cfg.getSyncError(),
                cfg.getCreatedAt(),
                cfg.getAppliedAt(),
                Stream.concat(daily, plans.stream()).sorted(BY_SCHEDULE_ID).toList()
        );
    }
}
