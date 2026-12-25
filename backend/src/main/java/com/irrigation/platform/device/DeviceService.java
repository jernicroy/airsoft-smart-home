package com.irrigation.platform.device;

import com.irrigation.platform.common.DomainException;
import com.irrigation.platform.common.TokenUtils;
import com.irrigation.platform.device.DeviceDtos.DeviceSummary;
import com.irrigation.platform.device.DeviceDtos.RegisterDeviceRequest;
import com.irrigation.platform.device.DeviceDtos.RegisterDeviceResponse;
import com.irrigation.platform.device.DeviceDtos.UpdateDeviceDetailsRequest;
import com.irrigation.platform.integration.IntegrationDtos.RtcSnapshot;
import com.irrigation.platform.integration.IntegrationDtos.WateringSnapshot;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

@Service
public class DeviceService {

    private final DeviceRepository deviceRepository;
    private final double staleMultiplier;
    private final double offlineMultiplier;

    public DeviceService(
            DeviceRepository deviceRepository,
            @Value("${irrigation.device.stale-multiplier:2.5}") double staleMultiplier,
            @Value("${irrigation.device.offline-multiplier:4.0}") double offlineMultiplier
    ) {
        this.deviceRepository = deviceRepository;
        this.staleMultiplier = staleMultiplier;
        this.offlineMultiplier = offlineMultiplier;
    }

    @Transactional(readOnly = true)
    public List<DeviceSummary> listDevices() {
        Instant now = Instant.now();
        return deviceRepository.findAllByOrderByDeviceIdAsc().stream()
                .map(d -> toSummary(d, now))
                .toList();
    }

    @Transactional(readOnly = true)
    public DeviceSummary getDeviceSummary(String deviceId) {
        DeviceEntity device = requireByDeviceId(deviceId);
        return toSummary(device, Instant.now());
    }

    @Transactional
    public DeviceSummary updateDetails(String deviceId, UpdateDeviceDetailsRequest request) {
        DeviceEntity device = requireByDeviceIdForUpdate(deviceId);
        device.setDisplayName(request.displayName().trim());
        device.setLocation(request.location() == null || request.location().isBlank() ? null : request.location().trim());
        return toSummary(device, Instant.now());
    }

    @Transactional
    public DeviceSummary updateConnection(String deviceId, String fixedIp) {
        DeviceEntity device = requireByDeviceIdForUpdate(deviceId);
        device.setLanIpOverride(DeviceLanAddress.fixedIp(fixedIp));
        return toSummary(device, Instant.now());
    }

    @Transactional(readOnly = true)
    public DeviceEntity requireByDeviceId(String deviceId) {
        return deviceRepository.findByDeviceId(deviceId)
                .orElseThrow(() -> new DomainException(HttpStatus.NOT_FOUND, "Device not found: " + deviceId));
    }

    @Transactional
    public DeviceEntity requireByDeviceIdForUpdate(String deviceId) {
        return deviceRepository.findByDeviceIdForUpdate(deviceId)
                .orElseThrow(() -> new DomainException(HttpStatus.NOT_FOUND, "Device not found: " + deviceId));
    }

    public void applySnapshots(DeviceEntity device, RtcSnapshot rtc, WateringSnapshot watering) {
        if (rtc != null) {
            device.setRtcAvailable(rtc.available());
            device.setRtcTimeValid(rtc.timeValid());
            device.setRtcDateTime(rtc.dateTime());
        }
        if (watering != null) {
            device.setValveCommandedOpen(watering.valveCommandedOpen());
            device.setWateringMode(watering.mode() != null ? watering.mode() : "NONE");
            device.setActiveScheduleId(watering.scheduleId());
            device.setWateringDurationSeconds(watering.durationSeconds());
            device.setWateringElapsedSeconds(watering.elapsedSeconds());
            device.setWateringRemainingSeconds(watering.remainingSeconds());
        }
    }

    @Transactional
    public RegisterDeviceResponse registerDevice(RegisterDeviceRequest request) {
        if (deviceRepository.existsByDeviceId(request.deviceId())) {
            throw new DomainException(HttpStatus.CONFLICT, "Device already exists: " + request.deviceId());
        }
        String timezone = (request.timezone() == null || request.timezone().isBlank())
                ? "Asia/Kolkata"
                : request.timezone().trim();
        validateTimezone(timezone);

        String rawToken = TokenUtils.generateToken();
        DeviceEntity device = createDeviceEntity(
                request.deviceId().trim(),
                request.displayName().trim(),
                request.location(),
                timezone,
                rawToken
        );
        device = deviceRepository.save(device);
        return new RegisterDeviceResponse(toSummary(device, Instant.now()), rawToken);
    }

    @Transactional
    public DeviceEntity ensureSeededDevice(String deviceId, String displayName, String location, String rawToken) {
        return deviceRepository.findByDeviceId(deviceId)
                .orElseGet(() -> deviceRepository.save(
                        createDeviceEntity(deviceId, displayName, location, "Asia/Kolkata", rawToken)
                ));
    }

    public DeviceAvailability computeAvailability(DeviceEntity device, Instant now) {
        if (device.getLastSeenAt() == null) {
            return DeviceAvailability.NEVER_SEEN;
        }
        long elapsedSeconds = Math.max(0, Duration.between(device.getLastSeenAt(), now).getSeconds());
        int interval = Math.max(10, device.getHeartbeatIntervalSeconds());
        if (elapsedSeconds <= Math.round(interval * staleMultiplier)) {
            return DeviceAvailability.ONLINE;
        }
        if (elapsedSeconds <= Math.round(interval * offlineMultiplier)) {
            return DeviceAvailability.STALE;
        }
        return DeviceAvailability.OFFLINE;
    }

    public DeviceSummary toSummary(DeviceEntity d, Instant now) {
        return new DeviceSummary(
                d.getDeviceId(),
                d.getDisplayName(),
                d.getLocation(),
                d.getTimezone(),
                computeAvailability(d, now),
                d.getLastSeenAt(),
                d.getUptimeSeconds(),
                d.getFirmwareVersion(),
                d.getHardwareVersion(),
                d.getLastIp(),
                d.getLanIpOverride(),
                DeviceLanAddress.targetIp(d.getLanIpOverride(), d.getLastIp()),
                d.getWifiSsid(),
                d.getSignalStrength(),
                d.getAppliedConfigVersion(),
                d.getDesiredConfigVersion(),
                d.isDesiredEnabled(),
                d.isAppliedEnabled(),
                d.getHeartbeatIntervalSeconds(),
                d.isRtcAvailable(),
                d.isRtcTimeValid(),
                d.getRtcDateTime(),
                d.isValveCommandedOpen(),
                d.getWateringMode(),
                d.getActiveScheduleId(),
                d.getWateringDurationSeconds(),
                d.getWateringElapsedSeconds(),
                d.getWateringRemainingSeconds()
        );
    }

    private static DeviceEntity createDeviceEntity(
            String deviceId,
            String displayName,
            String location,
            String timezone,
            String rawToken
    ) {
        DeviceEntity device = new DeviceEntity();
        device.setDeviceId(deviceId);
        device.setDisplayName(displayName);
        device.setLocation(location);
        device.setTimezone(timezone);
        device.setTokenHash(TokenUtils.sha256Hex(rawToken));
        return device;
    }

    private static void validateTimezone(String timezone) {
        try {
            ZoneId.of(timezone);
        } catch (Exception ex) {
            throw new DomainException(HttpStatus.BAD_REQUEST, "Invalid timezone: " + timezone);
        }
    }
}
