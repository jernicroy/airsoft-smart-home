#ifndef IRRIGATION_BACKEND_CLIENT_H
#define IRRIGATION_BACKEND_CLIENT_H

#include <Arduino.h>
#include <ArduinoJson.h>

#include "ConfigManager.h"
#include "RTCManager.h"
#include "ValveController.h"
#include "WiFiManagerService.h"

class BackendClient {

public:
    BackendClient(
        ConfigManager& configManager,
        WiFiManagerService& wifiManager,
        RTCManager& rtcManager,
        ValveController& valveController,
        WateringRunJournal& runJournal
    );

    void begin();
    void update();

private:
    ConfigManager& configManager;
    WiFiManagerService& wifiManager;
    RTCManager& rtcManager;
    ValveController& valveController;
    WateringRunJournal& runJournal;

    unsigned long lastPollAt = 0;
    unsigned long nextPollIntervalMs = 0;
    bool hadRunBacklog = false;

    bool hasPendingSyncResult = false;
    int lastSyncVersion = 0;
    bool lastSyncApplied = false;
    String lastSyncError;

    void sendHeartbeat();
    void processHeartbeatResponse(const String& body);
    void applyDesiredConfig(JsonObject desiredConfig);
    void executeCommand(JsonObject command);
    void sendCommandAck(
        const String& commandId,
        const char* status,
        const String& message
    );
};

#endif
