
#include "AppConfig.h"
#include "ValveController.h"
#include "WiFiManagerService.h"
#include "ConfigManager.h"
#include "RTCManager.h"
#include "ApiServer.h"
#include "Scheduler.h"
#include "DiagnosticsManager.h"
#include "BackendClient.h"

// Application components

WiFiManagerService wifiManager;

ConfigManager configManager;

RTCManager rtcManager;

WateringRunJournal runJournal(rtcManager, configManager);
ValveController valveController(runJournal);

DiagnosticsManager diagnosticsManager(
    rtcManager,
    valveController,
    wifiManager
);

ApiServer apiServer(
    configManager,
    wifiManager,
    rtcManager,
    valveController,
    diagnosticsManager
);

Scheduler scheduler(
    configManager,
    rtcManager,
    valveController
);

BackendClient backendClient(
    configManager,
    wifiManager,
    rtcManager,
    valveController,
    runJournal
);

void setup() {

    Serial.begin(115200);

    valveController.begin();

    Serial.println("==============================");
    Serial.println("Smart Irrigation System");
    Serial.println("==============================");

    Serial.print("Device ID: ");
    Serial.println(AppConfig::DEVICE_ID);

    Serial.print("Firmware Version: ");
    Serial.println(AppConfig::FIRMWARE_VERSION);

    configManager.begin();

    rtcManager.begin();
    runJournal.begin();

    scheduler.begin();

    diagnosticsManager.begin();

    wifiManager.begin();

    apiServer.begin();

    backendClient.begin();

    Serial.println("Application initialized!");
}

void loop() {

    valveController.update();

    rtcManager.update();

    scheduler.update();

    wifiManager.update();

    apiServer.update();

    valveController.update();

    backendClient.update();

    valveController.update();
    if (!valveController.isCommandedOpen() || valveController.getRemainingSeconds() > 3) {
        runJournal.retryStorage();
    }

    delay(10);
}
