
#ifndef IRRIGATION_API_SERVER_H
#define IRRIGATION_API_SERVER_H

#include <Arduino.h>
#include <WebServer.h>

#include "ConfigManager.h"
#include "WiFiManagerService.h"
#include "RTCManager.h"
#include "ValveController.h"
#include "DiagnosticsManager.h"

class ApiServer {

public:

    ApiServer(
        ConfigManager& configManager,
        WiFiManagerService& wifiManager,
        RTCManager& rtcManager,
        ValveController& valveController,
        DiagnosticsManager& diagnosticsManager
    );

    void begin();
    void update();

private:

    WebServer server;

    ConfigManager& configManager;
    WiFiManagerService& wifiManager;
    RTCManager& rtcManager;
    ValveController& valveController;

    void handleOpenValve();

    void handleCloseValve();
    void handleGetStatus();

    void handleGetRTC();
    void handleUpdateRTC();

    bool started = false;

    void registerRoutes();

    void handleHealth();
    void handleGetConfig();
    void handleUpdateConfig();
    void handleNotFound();


    DiagnosticsManager& diagnosticsManager;
    void handleGetDiagnostics();

    void sendError(
        int statusCode,
        const String& message
    );

};

#endif
