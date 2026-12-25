
#include "Scheduler.h"
#include "AppConfig.h"

Scheduler::Scheduler(
    ConfigManager& configManager,
    RTCManager& rtcManager,
    ValveController& valveController
) :
    configManager(configManager),
    rtcManager(rtcManager),
    valveController(valveController) {
}

void Scheduler::begin() {

    storageAvailable = preferences.begin(
        AppConfig::NVS_SCHEDULER_NAMESPACE,
        false
    );

    if (!storageAvailable) {

        Serial.println(
            "[Scheduler] NVS initialization failed"
        );

        return;
    }

    if (preferences.isKey(
            AppConfig::NVS_LAST_SLOT_KEY)) {

        lastProcessedSlot = preferences.getUInt(
            AppConfig::NVS_LAST_SLOT_KEY,
            UINT32_MAX
        );

        if (lastProcessedSlot == UINT32_MAX) {

            storageAvailable = false;

            Serial.println(
                "[Scheduler] Failed to load marker"
            );

            return;
        }
    }

    Serial.println("[Scheduler] Initialized");
}



bool Scheduler::saveProcessedSlot(uint32_t slot) {

    if (!storageAvailable ||
        slot <= lastProcessedSlot) {

        return false;
    }

    size_t bytesWritten = preferences.putUInt(
        AppConfig::NVS_LAST_SLOT_KEY,
        slot
    );

    if (bytesWritten != sizeof(uint32_t)) {

        storageAvailable = false;

        Serial.println(
            "[Scheduler] Failed to save time slot"
        );

        return false;
    }

    uint32_t savedSlot = preferences.getUInt(
        AppConfig::NVS_LAST_SLOT_KEY,
        UINT32_MAX
    );

    if (savedSlot != slot) {

        storageAvailable = false;

        Serial.println(
            "[Scheduler] Slot verification failed"
        );

        return false;
    }

    lastProcessedSlot = slot;

    return true;
}


void Scheduler::processSchedules(
    const DateTime& now,
    uint32_t currentSlot
) {

    const IrrigationConfig& config =
        configManager.getTypedConfig();

    if (!config.enabled ||
        !storageAvailable ||
        currentSlot <= lastProcessedSlot) {

        return;
    }

    for (int i = 0; i < config.scheduleCount; i++) {

        const WateringSchedule& schedule =
            config.schedules[i];

        if (!schedule.enabled) {

            continue;
        }

        if (schedule.hour != now.hour() ||
            schedule.minute != now.minute()) {

            continue;
        }

        Serial.printf(
            "[Scheduler] Schedule %d matched at %02d:%02d\n",
            schedule.id,
            (int)now.hour(),
            (int)now.minute()
        );

        // Validate watering duration

        if (schedule.durationSeconds == 0 ||
            schedule.durationSeconds >
                config.maxWateringDurationSeconds ||
            schedule.durationSeconds >
                AppConfig::MAX_DURATION) {

            Serial.println(
                "[Scheduler] Invalid watering duration"
            );

            continue;
        }

        // Persist before attempting to open the valve

        if (!saveProcessedSlot(currentSlot)) {

            Serial.println(
                "[Scheduler] Execution prevented"
            );

            return;
        }

        // Prevent overlapping watering cycles

        if (valveController.isCommandedOpen()) {

            Serial.println(
                "[Scheduler] Valve busy. Schedule skipped"
            );

            return;
        }

        bool opened = valveController.open(
            schedule.durationSeconds,
            WateringMode::SCHEDULED,
            schedule.id
        );

        if (opened) {

            Serial.printf(
                "[Scheduler] Schedule %d started for %lu seconds\n",
                schedule.id,
                (unsigned long)schedule.durationSeconds
            );

        } else {

            Serial.println(
                "[Scheduler] Failed to open valve"
            );
        }

        // Only one watering cycle per time slot

        return;
    }
}


void Scheduler::update() {

    const IrrigationConfig& config =
        configManager.getTypedConfig();

    // Close the valve when configuration is disabled

    if (!config.enabled) {

        if (valveController.isCommandedOpen()) {

            valveController.close(WateringRunEnd::CONFIG_DISABLED);

            Serial.println(
                "[Scheduler] Watering disabled"
            );
        }
    }

    // Check RTC once every second

    uint32_t currentMillis = millis();

    if (currentMillis - lastCheckTime <
        AppConfig::SCHEDULER_CHECK_INTERVAL) {

        return;
    }

    lastCheckTime = currentMillis;

    DateTime now;

    if (!rtcManager.getDateTime(now)) {

        clockInitialized = false;

        if (valveController.isCommandedOpen()) {

            valveController.close(WateringRunEnd::CLOCK_INVALID);

            Serial.println(
                "[Scheduler] Invalid RTC. Valve closed"
            );
        }

        return;
    }

    // Unique minute identifier

    uint32_t currentSlot = now.unixtime() / 60UL;

    // Skip the current minute after startup
    // or RTC recovery

    if (!clockInitialized) {

        observedSlot = currentSlot;

        clockInitialized = true;

        return;
    }

    // Prevent repeated processing within a minute

    if (currentSlot == observedSlot) {

        return;
    }

    uint32_t previousSlot = observedSlot;

    observedSlot = currentSlot;

    // Do not execute missed schedules or execute
    // immediately following a clock adjustment

    if (currentSlot != previousSlot + 1UL) {

        Serial.println(
            "[Scheduler] Clock discontinuity detected"
        );

        return;
    }

    processSchedules(now, currentSlot);
}
