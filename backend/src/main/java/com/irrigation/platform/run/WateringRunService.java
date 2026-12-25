package com.irrigation.platform.run;

import com.irrigation.platform.device.DeviceEntity;
import com.irrigation.platform.device.DeviceService;
import com.irrigation.platform.run.WateringRunDtos.EndReason;
import com.irrigation.platform.run.WateringRunDtos.Mode;
import com.irrigation.platform.run.WateringRunDtos.RecordedRun;
import com.irrigation.platform.run.WateringRunDtos.RunHistory;
import com.irrigation.platform.run.WateringRunDtos.RunLogReport;
import com.irrigation.platform.run.WateringRunDtos.SyncedRun;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

@Service
public class WateringRunService {
    private static final int PAGE_SIZE = 50;
    private static final String INSERT_RUN = """
            INSERT INTO watering_runs (device_fk, run_id, mode, schedule_id, config_version, opened_at,
                closed_at, timezone, planned_seconds, elapsed_millis, end_reason, received_at)
            SELECT ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?
            WHERE NOT EXISTS (SELECT 1 FROM watering_runs WHERE device_fk = ? AND run_id = ?)
            """;

    private static final String HISTORY_SELECT = """
            SELECT id, run_id, mode, schedule_id, config_version, opened_at, closed_at, timezone,
                planned_seconds, elapsed_millis, end_reason, received_at
            FROM watering_runs
            """;

    private final JdbcTemplate jdbc;
    private final DeviceService deviceService;

    public WateringRunService(JdbcTemplate jdbc, DeviceService deviceService) {
        this.jdbc = jdbc;
        this.deviceService = deviceService;
    }

    // The heartbeat transaction holds the device row lock, so a repeat upload cannot race the first insert.
    public List<String> recordRuns(DeviceEntity device, RunLogReport report, Instant receivedAt) {
        if (report == null) return List.of();
        OffsetDateTime received = receivedAt.atOffset(ZoneOffset.UTC);
        for (RecordedRun run : report.runs()) {
            jdbc.update(INSERT_RUN, device.getId(), run.runId(), run.mode().name(), run.scheduleId(),
                    run.configVersion(), run.openedAt(), run.closedAt(), report.timezone(), run.plannedSeconds(),
                    run.elapsedMillis(), run.endReason().name(), received, device.getId(), run.runId());
        }
        return report.runs().stream().map(RecordedRun::runId).toList();
    }

    @Transactional(readOnly = true)
    public RunHistory getHistory(String deviceId, LocalDate date, Long beforeId) {
        DeviceEntity device = deviceService.requireByDeviceId(deviceId);
        String filter = " WHERE device_fk = ?";
        List<Object> args = new ArrayList<>();
        args.add(device.getId());
        if (date != null) {
            filter += " AND COALESCE(opened_at, closed_at) >= ? AND COALESCE(opened_at, closed_at) < ?";
            args.add(date.atStartOfDay());
            args.add(date.plusDays(1).atStartOfDay());
        }
        Summary summary = jdbc.queryForObject("""
                SELECT COUNT(*) AS run_count,
                    COALESCE(SUM(CASE WHEN end_reason <> 'RESTART' THEN elapsed_millis END), 0) AS recorded_millis,
                    COUNT(CASE WHEN end_reason = 'RESTART' OR elapsed_millis IS NULL THEN 1 END) AS incomplete_runs
                FROM watering_runs
                """ + filter, (rs, row) -> new Summary(rs.getLong("run_count"),
                rs.getLong("recorded_millis"), rs.getLong("incomplete_runs")), args.toArray());

        if (beforeId != null) {
            filter += " AND id < ?";
            args.add(beforeId);
        }
        args.add(PAGE_SIZE + 1);
        List<HistoryRow> rows = jdbc.query(HISTORY_SELECT + filter + " ORDER BY id DESC LIMIT ?", (rs, row) -> {
            RecordedRun run = new RecordedRun(
                    rs.getString("run_id"), Mode.valueOf(rs.getString("mode")),
                    rs.getObject("schedule_id", Integer.class), rs.getInt("config_version"),
                    rs.getObject("opened_at", LocalDateTime.class), rs.getObject("closed_at", LocalDateTime.class),
                    rs.getInt("planned_seconds"), rs.getObject("elapsed_millis", Long.class),
                    EndReason.valueOf(rs.getString("end_reason"))
            );
            return new HistoryRow(rs.getLong("id"), new SyncedRun(run, rs.getString("timezone"),
                    rs.getObject("received_at", OffsetDateTime.class).toInstant()));
        }, args.toArray());

        int size = Math.min(rows.size(), PAGE_SIZE);
        Long next = rows.size() > PAGE_SIZE ? rows.get(size - 1).id() : null;
        return new RunHistory(rows.subList(0, size).stream().map(HistoryRow::run).toList(), next,
                summary.runCount(), summary.recordedMillis(), summary.incompleteRuns(),
                device.getRunLogStorageHealthy(), device.getRunLogDropped());
    }

    private record Summary(long runCount, long recordedMillis, long incompleteRuns) {}

    private record HistoryRow(long id, SyncedRun run) {}
}
