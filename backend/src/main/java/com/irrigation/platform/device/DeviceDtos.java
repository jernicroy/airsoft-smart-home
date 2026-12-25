package com.irrigation.platform.device;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class DeviceDtos {

    private DeviceDtos() {}

    public record RegisterDeviceRequest(
            @NotBlank
            @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "must contain only letters, digits, '-' or '_'")
            String deviceId,
            @NotBlank @Size(max = 120) String displayName,
            @Size(max = 160) String location,
            @Size(max = 64) String timezone
    ) {}

    public record RegisterDeviceResponse(
            DeviceSummary device,
            String rawDeviceToken
    ) {}

    public record UpdateDeviceDetailsRequest(
            @NotBlank @Size(max = 120) String displayName,
            @Size(max = 160) String location
    ) {}

    public record UpdateDeviceConnectionRequest(@Size(max = 45) String fixedIp) {}

    public enum LanTestStatus { CONNECTED, WRONG_DEVICE, UNREACHABLE, INVALID_RESPONSE, NO_ADDRESS, DISABLED }

    public record LanTestResponse(String ipAddress, LanTestStatus status) {}

    public record DeviceSummary(
            String deviceId,
            String displayName,
            String location,
            String timezone,
            DeviceAvailability availability,
            Instant lastSeenAt,
            Long uptimeSeconds,
            String firmwareVersion,
            String hardwareVersion,
            String lastIp,
            String lanIpOverride,
            String lanTargetIp,
            String wifiSsid,
            Integer signalStrength,
            int appliedConfigVersion,
            int desiredConfigVersion,
            boolean desiredEnabled,
            boolean appliedEnabled,
            int heartbeatIntervalSeconds,
            boolean rtcAvailable,
            boolean rtcTimeValid,
            String rtcDateTime,
            boolean valveCommandedOpen,
            String wateringMode,
            Integer activeScheduleId,
            int wateringDurationSeconds,
            int wateringElapsedSeconds,
            int wateringRemainingSeconds
    ) {}
}
