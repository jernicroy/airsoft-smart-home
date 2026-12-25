package com.irrigation.platform.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.irrigation.platform.common.DomainException;
import com.irrigation.platform.config.ConfigDtos.ScheduleDto;
import com.irrigation.platform.config.ConfigDtos.ScheduleFrequency;
import com.irrigation.platform.config.ConfigDtos.UpdateDeviceConfigRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConfigValidationServiceTest {

    private final ConfigValidationService service = new ConfigValidationService(new ObjectMapper());

    @Test
    void acceptsValidNonOverlappingSchedules() {
        UpdateDeviceConfigRequest req = new UpdateDeviceConfigRequest(
                true,
                1800,
                60,
                List.of(
                        new ScheduleDto(1, "07:00", 600, true),
                        new ScheduleDto(2, "07:10", 300, true),
                        new ScheduleDto(3, "07:05", 300, false) // disabled does not overlap
                )
        );

        service.validate(req);
        String json = service.buildEspJson("ESP-Prototype-01", 2, req);
        assertThat(json).contains("\"configVersion\":2").contains("\"startTime\":\"07:00\"");
    }

    @Test
    void rejectsOverlappingEnabledSchedulesIncludingMidnightWrap() {
        UpdateDeviceConfigRequest sameDayOverlap = new UpdateDeviceConfigRequest(
                true,
                1800,
                60,
                List.of(
                        new ScheduleDto(1, "07:00", 600, true),
                        new ScheduleDto(2, "07:05", 120, true)
                )
        );

        assertThatThrownBy(() -> service.validate(sameDayOverlap))
                .isInstanceOf(DomainException.class)
                .hasMessageContaining("overlap");

        UpdateDeviceConfigRequest midnightOverlap = new UpdateDeviceConfigRequest(
                true,
                1800,
                60,
                List.of(
                        new ScheduleDto(1, "23:50", 1800, true), // 23:50 -> 00:20
                        new ScheduleDto(2, "00:10", 300, true)
                )
        );

        assertThatThrownBy(() -> service.validate(midnightOverlap))
                .isInstanceOf(DomainException.class)
                .hasMessageContaining("overlap");
    }

    @Test
    void rejectsMoreThanTenSchedulesAndLimitsAboveTwoHours() {
        List<ScheduleDto> eleven = new ArrayList<>();
        for (int i = 1; i <= 11; i++) {
            eleven.add(new ScheduleDto(i, String.format("%02d:00", i), 60, true));
        }

        UpdateDeviceConfigRequest tooMany = new UpdateDeviceConfigRequest(true, 1800, 60, eleven);
        assertThatThrownBy(() -> service.validate(tooMany))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).getStatus())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        UpdateDeviceConfigRequest tooLong = new UpdateDeviceConfigRequest(
                true,
                7201,
                60,
                List.of(new ScheduleDto(1, "07:00", 60, true))
        );
        assertThatThrownBy(() -> service.validate(tooLong))
                .isInstanceOf(DomainException.class);
    }

    @Test
    void weeklyAndOneTimeSchedulesConflictOnlyWhenTheirWindowsIntersect() {
        var sunday = new ScheduleDto(1, "23:59", 120, true, ScheduleFrequency.WEEKLY, List.of(DayOfWeek.SUNDAY), null);
        var monday = new ScheduleDto(2, "00:01", 60, true, ScheduleFrequency.WEEKLY, List.of(DayOfWeek.MONDAY), null);
        var oneTime = new ScheduleDto(3, "00:00", 60, true, ScheduleFrequency.ONCE, List.of(), LocalDate.of(2026, 12, 14));

        service.validate(new UpdateDeviceConfigRequest(true, 1800, 60, List.of(sunday, monday)));
        assertThatThrownBy(() -> service.validate(new UpdateDeviceConfigRequest(true, 1800, 60, List.of(sunday, oneTime))))
                .isInstanceOf(DomainException.class)
                .hasMessageContaining("overlap");
        service.validate(new UpdateDeviceConfigRequest(true, 1800, 60, List.of(monday, oneTime)));
    }

    @Test
    void rejectsMissingWeekdaysAndOmitsUnsupportedScheduleTypesFromDevicePayload() {
        var invalid = new ScheduleDto(1, "07:00", 60, true, ScheduleFrequency.WEEKLY, List.of(), null);
        assertThatThrownBy(() -> service.validate(new UpdateDeviceConfigRequest(true, 1800, 60, List.of(invalid))))
                .isInstanceOf(DomainException.class)
                .hasMessageContaining("weekdays");

        var daily = new ScheduleDto(2, "08:00", 120, true);
        var weekly = new ScheduleDto(3, "07:00", 60, true, ScheduleFrequency.WEEKLY, List.of(DayOfWeek.MONDAY), null);
        var oneTime = new ScheduleDto(4, "09:00", 60, true, ScheduleFrequency.ONCE, List.of(), LocalDate.of(2026, 12, 14));
        var request = new UpdateDeviceConfigRequest(true, 1800, 60, List.of(daily, weekly, oneTime));

        service.validate(request);
        assertThat(service.buildEspJson("ESP-Prototype-01", 2, request))
                .contains("\"schedules\":[{\"id\":2,\"startTime\":\"08:00\",\"durationSeconds\":120,\"enabled\":true}]")
                .doesNotContain("frequency", "daysOfWeek", "\"date\"");
    }

    @Test
    void acceptsTwoHourPlansWithoutIncreasingTheControllerLimit() {
        var longDaily = new ScheduleDto(1, "22:30", 7200, true);
        var daily = new ScheduleDto(2, "00:30", 1800, true);
        var request = new UpdateDeviceConfigRequest(true, 1800, 60, List.of(longDaily, daily));
        service.validate(request);
        assertThat(service.buildEspJson("ESP-Prototype-01", 2, request))
                .contains("\"maxWateringDurationSeconds\":1800", "\"id\":2")
                .doesNotContain("\"id\":1", "7200");

        var tooLong = new ScheduleDto(1, "22:30", 7201, true);
        assertThatThrownBy(() -> service.validate(new UpdateDeviceConfigRequest(true, 1800, 60, List.of(tooLong))))
                .isInstanceOf(DomainException.class)
                .hasMessageContaining("7200");
        var shortLimit = new UpdateDeviceConfigRequest(true, 600, 60, List.of(daily));
        service.validate(shortLimit);
        assertThat(service.buildEspJson("ESP-Prototype-01", 2, shortLimit)).contains("\"schedules\":[]");
    }
}
