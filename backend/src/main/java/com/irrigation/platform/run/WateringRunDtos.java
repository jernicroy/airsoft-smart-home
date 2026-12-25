package com.irrigation.platform.run;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

public final class WateringRunDtos {
    private WateringRunDtos() {}

    public enum Mode { MANUAL, SCHEDULED }

    public enum EndReason { TIMER, STOP_REQUESTED, DISABLED, CLOCK_INVALID, RESTART }

    public record RunLogReport(
            boolean storageHealthy,
            @PositiveOrZero long droppedRuns,
            @NotBlank @Size(max = 64) String timezone,
            @NotNull @Size(max = 8) List<@NotNull @Valid RecordedRun> runs
    ) {}

    public record RecordedRun(
            @NotNull @Pattern(regexp = "[0-9a-f]{32}") String runId,
            @NotNull Mode mode,
            @Positive Integer scheduleId,
            @PositiveOrZero int configVersion,
            LocalDateTime openedAt,
            LocalDateTime closedAt,
            @Min(1) @Max(7200) int plannedSeconds,
            @PositiveOrZero @Max(4294967295L) Long elapsedMillis,
            @NotNull EndReason endReason
    ) {}

    public record SyncedRun(RecordedRun run, String timezone, Instant receivedAt) {}

    public record RunHistory(
            List<SyncedRun> runs,
            Long nextBeforeId,
            long runCount,
            long recordedMillis,
            long incompleteRuns,
            Boolean storageHealthy,
            Long droppedRuns
    ) {}
}
