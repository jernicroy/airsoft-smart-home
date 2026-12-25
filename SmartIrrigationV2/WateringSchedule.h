
#ifndef WATERING_SCHEDULE_H
#define WATERING_SCHEDULE_H

#include <Arduino.h>

struct WateringSchedule {

    int id = 0;

    uint8_t hour = 0;

    uint8_t minute = 0;

    uint32_t durationSeconds = 0;

    bool enabled = false;
};

#endif
