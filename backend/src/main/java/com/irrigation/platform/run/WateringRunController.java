package com.irrigation.platform.run;

import com.irrigation.platform.run.WateringRunDtos.RunHistory;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/devices/{deviceId}/watering-runs")
public class WateringRunController {
    private final WateringRunService wateringRuns;

    public WateringRunController(WateringRunService wateringRuns) {
        this.wateringRuns = wateringRuns;
    }

    @GetMapping
    public RunHistory getHistory(
            @PathVariable String deviceId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long beforeId
    ) {
        return wateringRuns.getHistory(deviceId, date, beforeId);
    }
}
