package com.irrigation.platform.config;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class ConfigDtos {

    private ConfigDtos() {}

    public enum ScheduleFrequency {
        DAILY,
        WEEKLY,
        ONCE
    }

    public record ScheduleDto(
            @Min(1) int id,
            @NotBlank @Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d$", message = "Choose a start time in hours and minutes")
            String startTime,
            @Min(1) @Max(ConfigValidationService.MAX_DURATION_SECONDS) int durationSeconds,
            boolean enabled,
            ScheduleFrequency frequency,
            List<@NotNull DayOfWeek> daysOfWeek,
            @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate date
    ) {
        public ScheduleDto {
            if (startTime != null && startTime.matches("\\d{2}:\\d{2}:00(?:\\.0+)?")) {
                startTime = startTime.substring(0, 5);
            }
            frequency = frequency == null ? ScheduleFrequency.DAILY : frequency;
            daysOfWeek = daysOfWeek == null ? List.of() : daysOfWeek;
        }

        public ScheduleDto(int id, String startTime, int durationSeconds, boolean enabled) {
            this(id, startTime, durationSeconds, enabled, ScheduleFrequency.DAILY, List.of(), null);
        }
    }

    public record UpdateDeviceConfigRequest(
            boolean enabled,
            @Min(1) @Max(ConfigValidationService.MAX_DURATION_SECONDS) int maxWateringDurationSeconds,
            @Min(10) @Max(3600) int heartbeatIntervalSeconds,
            @NotNull @Size(max = 10) List<@NotNull @Valid ScheduleDto> schedules
    ) {}

    public record DeviceConfigResponse(
            String deviceId,
            int configVersion,
            int appliedConfigVersion,
            boolean enabled,
            int maxWateringDurationSeconds,
            int heartbeatIntervalSeconds,
            ConfigSyncStatus syncStatus,
            String syncError,
            Instant createdAt,
            Instant appliedAt,
            List<ScheduleDto> schedules
    ) {}

    // Keep this payload compatible with the controller's daily-only scheduler.
    public record EspConfigPayload(
            String deviceId,
            int configVersion,
            boolean enabled,
            int maxWateringDurationSeconds,
            int heartbeatIntervalSeconds,
            List<EspSchedule> schedules
    ) {}

    public record EspSchedule(int id, String startTime, int durationSeconds, boolean enabled) {}
}
