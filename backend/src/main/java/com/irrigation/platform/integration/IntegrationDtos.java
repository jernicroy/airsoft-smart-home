package com.irrigation.platform.integration;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.irrigation.platform.command.CommandType;
import com.irrigation.platform.config.ConfigDtos.EspConfigPayload;
import com.irrigation.platform.run.WateringRunDtos.RunLogReport;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class IntegrationDtos {

    private IntegrationDtos() {}

    public record NetworkSnapshot(
            boolean connected,
            String ipAddress,
            String ssid,
            Integer signalStrength
    ) {}

    public record RtcSnapshot(
            boolean available,
            boolean timeValid,
            String timezone,
            String dateTime
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record WateringSnapshot(
            boolean active,
            boolean valveCommandedOpen,
            String mode,
            Integer scheduleId,
            int durationSeconds,
            int elapsedSeconds,
            int remainingSeconds
    ) {}

    public record ConfigSyncResult(
            int configVersion,
            boolean applied,
            String error
    ) {}

    public record HeartbeatRequest(
            @NotBlank String deviceId,
            String firmwareVersion,
            String hardwareVersion,
            Long uptimeSeconds,
            int configVersion,
            boolean enabled,
            @Valid NetworkSnapshot network,
            @Valid RtcSnapshot rtc,
            @Valid WateringSnapshot watering,
            @Valid ConfigSyncResult configSyncResult,
            @Valid RunLogReport wateringRunLog
    ) {}

    public record PendingCommandDto(
            UUID commandId,
            CommandType type,
            Integer durationSeconds,
            String dateTime,
            Instant expiresAt
    ) {}

    public record HeartbeatResponse(
            Instant serverTimeUtc,
            EspConfigPayload desiredConfig,
            List<PendingCommandDto> pendingCommands,
            List<String> wateringRunAcks
    ) {}

    public enum AckOutcome {
        ACKED,
        REJECTED,
        FAILED
    }

    public record CommandAckRequest(
            @NotNull AckOutcome status,
            String message,
            Boolean valveCommandedOpen,
            String rtcDateTime
    ) {}
}
