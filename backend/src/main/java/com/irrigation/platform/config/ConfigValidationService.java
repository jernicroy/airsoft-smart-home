package com.irrigation.platform.config;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.irrigation.platform.common.DomainException;
import com.irrigation.platform.config.ConfigDtos.EspConfigPayload;
import com.irrigation.platform.config.ConfigDtos.EspSchedule;
import com.irrigation.platform.config.ConfigDtos.ScheduleDto;
import com.irrigation.platform.config.ConfigDtos.ScheduleFrequency;
import com.irrigation.platform.config.ConfigDtos.UpdateDeviceConfigRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class ConfigValidationService {

    public static final int MAX_DURATION_SECONDS = 2 * 60 * 60;
    public static final int MAX_SCHEDULES = 10;
    public static final int MAX_NVS_JSON_BYTES = 3999;
    private static final int SECONDS_PER_DAY = 86_400;
    private static final LocalDate MONDAY = LocalDate.of(2000, 1, 3);

    private final ObjectMapper objectMapper;

    public ConfigValidationService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    void validate(UpdateDeviceConfigRequest request) {
        int configuredLimit = request.maxWateringDurationSeconds();
        if (configuredLimit < 1 || configuredLimit > MAX_DURATION_SECONDS) {
            throw new DomainException(HttpStatus.BAD_REQUEST, "Controller watering limit must be between 1 and "
                    + MAX_DURATION_SECONDS + " seconds");
        }
        if (request.heartbeatIntervalSeconds() < 10 || request.heartbeatIntervalSeconds() > 3600) {
            throw new DomainException(HttpStatus.BAD_REQUEST, "heartbeatIntervalSeconds must be between 10 and 3600");
        }
        if (request.schedules().size() > MAX_SCHEDULES) {
            throw new DomainException(HttpStatus.BAD_REQUEST, "Maximum 10 schedules allowed");
        }

        Set<Integer> seenIds = new HashSet<>();
        List<ScheduleWindow> enabledWindows = new ArrayList<>();

        for (ScheduleDto schedule : request.schedules()) {
            if (schedule.id() < 1) {
                throw new DomainException(HttpStatus.BAD_REQUEST, "Schedule ID must be positive");
            }
            if (!seenIds.add(schedule.id())) {
                throw new DomainException(HttpStatus.BAD_REQUEST, "Duplicate schedule ID: " + schedule.id());
            }
            if (schedule.durationSeconds() < 1 || schedule.durationSeconds() > MAX_DURATION_SECONDS) {
                throw new DomainException(
                        HttpStatus.BAD_REQUEST,
                        "Schedule " + schedule.id() + " duration must be 1.." + MAX_DURATION_SECONDS + " seconds"
                );
            }
            int startSecond = parseStartSecond(schedule.startTime());
            validateFrequency(schedule);
            if (schedule.enabled()) {
                ScheduleWindow window = new ScheduleWindow(schedule, startSecond);
                for (ScheduleWindow earlier : enabledWindows) {
                    if (window.overlaps(earlier)) {
                        throw new DomainException(
                                HttpStatus.BAD_REQUEST,
                                "Enabled schedules " + earlier.schedule.id() + " and " + schedule.id() + " overlap"
                        );
                    }
                }
                enabledWindows.add(window);
            }
        }
    }

    static boolean isPlanOnly(ScheduleDto schedule, int configuredLimit) {
        return schedule.frequency() != ScheduleFrequency.DAILY || schedule.durationSeconds() > configuredLimit;
    }

    String buildEspJson(String deviceId, int configVersion, UpdateDeviceConfigRequest request) {
        if (configVersion < 1) {
            throw new DomainException(HttpStatus.BAD_REQUEST, "configVersion must be >= 1");
        }
        EspConfigPayload payload = new EspConfigPayload(
                deviceId,
                configVersion,
                request.enabled(),
                request.maxWateringDurationSeconds(),
                request.heartbeatIntervalSeconds(),
                request.schedules().stream()
                        .filter(schedule -> !isPlanOnly(schedule, request.maxWateringDurationSeconds()))
                        .map(schedule -> new EspSchedule(schedule.id(), schedule.startTime(), schedule.durationSeconds(), schedule.enabled()))
                        .toList()
        );

        String compactedJson;
        try {
            compactedJson = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new DomainException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to serialize ESP32 config");
        }

        if (compactedJson.getBytes(StandardCharsets.UTF_8).length > MAX_NVS_JSON_BYTES) {
            throw new DomainException(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "Serialized configuration exceeds ESP32 NVS limit of 3999 bytes"
            );
        }
        return compactedJson;
    }

    private static int parseStartSecond(String time) {
        if (time != null && time.length() == 5) {
            try {
                return LocalTime.parse(time).toSecondOfDay();
            } catch (DateTimeParseException ignored) {
                // Report the same error for an invalid time and an invalid format.
            }
        }
        throw new DomainException(HttpStatus.BAD_REQUEST, "Invalid start time: " + time + ". Use HH:mm.");
    }

    private static void validateFrequency(ScheduleDto schedule) {
        var days = schedule.daysOfWeek();
        boolean valid = switch (schedule.frequency()) {
            case DAILY -> days.isEmpty() && schedule.date() == null;
            case WEEKLY -> !days.isEmpty() && new HashSet<>(days).size() == days.size()
                    && days.stream().allMatch(day -> day != null) && schedule.date() == null;
            case ONCE -> days.isEmpty() && schedule.date() != null
                    && schedule.date().getYear() >= 1 && schedule.date().getYear() <= 9999;
        };
        if (!valid) {
            String requirement = switch (schedule.frequency()) {
                case DAILY -> "must have no weekday or date selection";
                case WEEKLY -> "requires one or more distinct weekdays";
                case ONCE -> "requires a valid calendar date";
            };
            throw new DomainException(HttpStatus.BAD_REQUEST, "Schedule " + schedule.id() + " " + requirement);
        }
    }

    private record ScheduleWindow(ScheduleDto schedule, int startSecond) {
        private boolean overlaps(ScheduleWindow other) {
            if (schedule.date() != null) {
                return overlapsOn(schedule.date(), other);
            }
            if (other.schedule.date() != null) {
                return other.overlapsOn(other.schedule.date(), this);
            }
            for (int day = 0; day < 7; day++) {
                LocalDate date = MONDAY.plusDays(day);
                if (occursOn(date) && overlapsOn(date, other)) {
                    return true;
                }
            }
            return false;
        }

        private boolean overlapsOn(LocalDate date, ScheduleWindow other) {
            // Runs last less than a day, so only the adjacent dates can cross midnight into this run.
            for (int offset = -1; offset <= 1; offset++) {
                int otherStart = other.startSecond + offset * SECONDS_PER_DAY;
                if (other.occursOn(date.plusDays(offset)) && startSecond < otherStart + other.schedule.durationSeconds()
                        && otherStart < startSecond + schedule.durationSeconds()) {
                    return true;
                }
            }
            return false;
        }

        private boolean occursOn(LocalDate date) {
            return schedule.frequency() == ScheduleFrequency.DAILY || schedule.daysOfWeek().contains(date.getDayOfWeek())
                    || date.equals(schedule.date());
        }
    }
}
