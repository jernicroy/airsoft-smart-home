
#ifndef VALVE_CONTROLLER_H
#define VALVE_CONTROLLER_H

#include <Arduino.h>
#include "WateringRunJournal.h"

enum class WateringMode {
    NONE,
    MANUAL,
    SCHEDULED
};

class ValveController {

public:
    explicit ValveController(WateringRunJournal& runJournal);

    void begin();

    void update();

    bool open(
        uint32_t durationSeconds,
        WateringMode mode = WateringMode::MANUAL,
        int scheduleId = 0
    );

    WateringMode getWateringMode() const;

    const char* getWateringModeName() const;

    int getActiveScheduleId() const;

    void close(WateringRunEnd reason = WateringRunEnd::STOP_REQUESTED);

    bool isCommandedOpen() const;

    uint32_t getRemainingSeconds() const;

    uint32_t getElapsedSeconds() const;

    uint32_t getDurationSeconds() const;

private:
    WateringRunJournal& runJournal;

    bool commandedOpen = false;

    uint32_t openedAt = 0;

    uint32_t durationMs = 0;

    WateringMode wateringMode = WateringMode::NONE;

    int activeScheduleId = 0;

};


#endif
