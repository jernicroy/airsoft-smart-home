
#ifndef IRRIGATION_DIAGNOSTICS_MANAGER_H
#define IRRIGATION_DIAGNOSTICS_MANAGER_H

#include <Arduino.h>
#include <ArduinoJson.h>

#include "RTCManager.h"
#include "ValveController.h"
#include "WiFiManagerService.h"

class DiagnosticsManager {

public:

    DiagnosticsManager(
        RTCManager& rtcManager,
        ValveController& valveController,
        WiFiManagerService& wifiManager
    );

    void begin();

    void collect(JsonDocument& doc);

private:

    RTCManager& rtcManager;

    ValveController& valveController;

    WiFiManagerService& wifiManager;

    void collectSystem(JsonObject system);

    void collectMemory(JsonObject memory);

    void collectStorage(JsonObject storage);

    void collectNetwork(JsonObject network);

    void collectComponents(JsonObject components);

    const char* getResetReason() const;
};

#endif
