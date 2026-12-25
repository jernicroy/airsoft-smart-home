
#ifndef IRRIGATION_SCHEDULER_H
#define IRRIGATION_SCHEDULER_H

#include <Arduino.h>
#include <Preferences.h>

#include "ConfigManager.h"
#include "RTCManager.h"
#include "ValveController.h"

class Scheduler {

public:

    Scheduler(
        ConfigManager& configManager,
        RTCManager& rtcManager,
        ValveController& valveController
    );

    void begin();

    void update();

private:

    ConfigManager& configManager;

    RTCManager& rtcManager;

    ValveController& valveController;

    Preferences preferences;

    bool storageAvailable = false;

    uint32_t lastProcessedSlot = 0;

    uint32_t lastCheckTime = 0;

    uint32_t observedSlot = 0;

    bool clockInitialized = false;

    bool saveProcessedSlot(uint32_t slot);

    void processSchedules(
        const DateTime& now,
        uint32_t currentSlot
    );
};

#endif
