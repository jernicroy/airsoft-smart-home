
#ifndef IRRIGATION_CONFIG_H
#define IRRIGATION_CONFIG_H

#include <Arduino.h>
#include "AppConfig.h"
#include "WateringSchedule.h"

struct IrrigationConfig {

    int configVersion = 0;

    bool enabled = false;

    uint32_t maxWateringDurationSeconds =
        AppConfig::MAX_DURATION;

    uint32_t heartbeatIntervalSeconds = 60;

    uint8_t scheduleCount = 0;

    WateringSchedule schedules[
        AppConfig::MAX_SCHEDULES
    ];
};

#endif
