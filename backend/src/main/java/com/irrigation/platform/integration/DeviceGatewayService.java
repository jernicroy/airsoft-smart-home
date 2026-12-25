package com.irrigation.platform.integration;

import com.irrigation.platform.command.CommandService;
import com.irrigation.platform.common.DomainException;
import com.irrigation.platform.config.ConfigDtos.EspConfigPayload;
import com.irrigation.platform.config.DeviceConfigService;
import com.irrigation.platform.device.DeviceEntity;
import com.irrigation.platform.device.DeviceRepository;
import com.irrigation.platform.device.DeviceService;
import com.irrigation.platform.integration.IntegrationDtos.CommandAckRequest;
import com.irrigation.platform.integration.IntegrationDtos.HeartbeatRequest;
import com.irrigation.platform.integration.IntegrationDtos.HeartbeatResponse;
import com.irrigation.platform.integration.IntegrationDtos.PendingCommandDto;
import com.irrigation.platform.run.WateringRunService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class DeviceGatewayService {

    private final DeviceService deviceService;
    private final DeviceRepository deviceRepository;
    private final DeviceConfigService configService;
    private final CommandService commandService;
    private final WateringRunService wateringRuns;

    public DeviceGatewayService(
            DeviceService deviceService,
            DeviceRepository deviceRepository,
            DeviceConfigService configService,
            CommandService commandService,
            WateringRunService wateringRuns
    ) {
        this.deviceService = deviceService;
        this.deviceRepository = deviceRepository;
        this.configService = configService;
        this.commandService = commandService;
        this.wateringRuns = wateringRuns;
    }

    @Transactional
    public HeartbeatResponse handleHeartbeat(String authenticatedDeviceId, HeartbeatRequest request) {
        if (!authenticatedDeviceId.equals(request.deviceId())) {
            throw new DomainException(HttpStatus.FORBIDDEN, "Authenticated token does not match deviceId");
        }

        Instant now = Instant.now();
        DeviceEntity device = deviceService.requireByDeviceIdForUpdate(authenticatedDeviceId);
        // A heartbeat that waited behind a LAN request can contain an older snapshot.
        if (device.getLastSeenAt() == null || !device.getLastSeenAt().isAfter(now)) {
            device.setLastSeenAt(now);
            device.setFirmwareVersion(request.firmwareVersion());
            device.setHardwareVersion(request.hardwareVersion());
            device.setUptimeSeconds(request.uptimeSeconds());
            device.setAppliedConfigVersion(request.configVersion());
            device.setAppliedEnabled(request.enabled());

            if (request.network() != null) {
                device.setLastIp(request.network().ipAddress());
                device.setWifiSsid(request.network().ssid());
                device.setSignalStrength(request.network().signalStrength());
            }
            deviceService.applySnapshots(device, request.rtc(), request.watering());
            if (request.wateringRunLog() != null) {
                device.setRunLogStorageHealthy(request.wateringRunLog().storageHealthy());
                device.setRunLogDropped(request.wateringRunLog().droppedRuns());
            }
            deviceRepository.save(device);
        }

        if (request.configSyncResult() != null) {
            configService.recordConfigSyncResult(
                    device,
                    request.configSyncResult().configVersion(),
                    request.configSyncResult().applied(),
                    request.configSyncResult().error()
            );
        }
        configService.markVersionAppliedIfPending(device, device.getAppliedConfigVersion());

        EspConfigPayload desiredConfig = configService
                .resolvePendingConfigForDevice(device, device.getAppliedConfigVersion())
                .orElse(null);

        Instant responseTime = Instant.now();
        List<PendingCommandDto> pendingCommands = commandService.fetchActiveForDelivery(device, responseTime);
        List<String> wateringRunAcks = wateringRuns.recordRuns(device, request.wateringRunLog(), now);

        return new HeartbeatResponse(responseTime, desiredConfig, pendingCommands, wateringRunAcks);
    }

    @Transactional
    public void handleCommandAck(String authenticatedDeviceId, UUID commandId, CommandAckRequest ack) {
        DeviceEntity device = deviceService.requireByDeviceIdForUpdate(authenticatedDeviceId);
        commandService.acknowledgeCommand(device, commandId, ack);
    }
}
