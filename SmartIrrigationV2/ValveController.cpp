
#include "ValveController.h"
#include "AppConfig.h"

ValveController::ValveController(WateringRunJournal& runJournal) : runJournal(runJournal) {}

// ===============================
// Initialization
// ===============================

void ValveController::begin() {

    digitalWrite(AppConfig::RELAY_PIN, HIGH);

    pinMode(AppConfig::RELAY_PIN, OUTPUT);

    close();

    Serial.println("[ValveController] Initialized");
}

// ===============================
// Open Valve
// ===============================


bool ValveController::open(
    uint32_t durationSeconds,
    WateringMode mode,
    int scheduleId
) {

    if (durationSeconds == 0 || durationSeconds > AppConfig::MAX_DURATION) {

        Serial.println("[ValveController] Invalid duration");

        return false;
    }

    if (commandedOpen) {

        Serial.println("[ValveController] Valve already open");

        return false;
    }

    if (mode == WateringMode::NONE ||
        (mode == WateringMode::SCHEDULED && scheduleId <= 0)) {

        return false;
    }

    durationMs = durationSeconds * 1000UL;

    wateringMode = mode;

    activeScheduleId =
        mode == WateringMode::SCHEDULED
        ? scheduleId
        : 0;

    digitalWrite(AppConfig::RELAY_PIN, LOW);
    openedAt = millis();

    commandedOpen = true;
    runJournal.recordStart(durationSeconds, activeScheduleId);

    Serial.printf(
        "[ValveController] Open commanded | Mode: %s | Duration: %lu seconds\n",
        getWateringModeName(),
        (unsigned long)durationSeconds
    );

    return true;
}


// ===============================
// Close Valve
// ===============================


void ValveController::close(WateringRunEnd reason) {

    digitalWrite(AppConfig::RELAY_PIN, HIGH);

    bool wasOpen = commandedOpen;
    uint32_t elapsed = millis() - openedAt;
    commandedOpen = false;

    openedAt = 0;

    durationMs = 0;

    wateringMode = WateringMode::NONE;

    activeScheduleId = 0;

    if (wasOpen) runJournal.recordStop(elapsed, reason);

    Serial.println("[ValveController] Close commanded");
}


// ===============================
// Monitor Watering Duration
// ===============================

void ValveController::update() {

    if (!commandedOpen) {

        return;
    }

    uint32_t elapsed = millis() - openedAt;

    if (elapsed >= durationMs) {

        close(WateringRunEnd::TIMER);

        Serial.println(
            "[ValveController] Watering duration completed"
        );
    } else if (durationMs - elapsed > 3000) {
        runJournal.checkpoint(elapsed);
    }
}

// ===============================
// Valve Status
// ===============================

bool ValveController::isCommandedOpen() const {

    return commandedOpen;
}

// ===============================
// Remaining Duration
// ===============================

uint32_t ValveController::getRemainingSeconds() const {

    if (!commandedOpen) {

        return 0;
    }

    uint32_t elapsed = millis() - openedAt;

    if (elapsed >= durationMs) {

        return 0;
    }

    uint32_t remainingMs = durationMs - elapsed;

    return (remainingMs + 999UL) / 1000UL;
}

// ===============================
// Elapsed Duration
// ===============================

uint32_t ValveController::getElapsedSeconds() const {

    if (!commandedOpen) {

        return 0;
    }

    return (millis() - openedAt) / 1000UL;
}

// ===============================
// Configured Duration
// ===============================

uint32_t ValveController::getDurationSeconds() const {

    return durationMs / 1000UL;
}



WateringMode ValveController::getWateringMode() const {

    return wateringMode;
}

const char* ValveController::getWateringModeName() const {

    switch (wateringMode) {

        case WateringMode::MANUAL:
            return "MANUAL";

        case WateringMode::SCHEDULED:
            return "SCHEDULED";

        default:
            return "NONE";
    }
}

int ValveController::getActiveScheduleId() const {

    return activeScheduleId;
}

