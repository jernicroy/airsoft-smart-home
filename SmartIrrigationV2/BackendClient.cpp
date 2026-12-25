#include "BackendClient.h"
#include "AppConfig.h"

#include <HTTPClient.h>
#include <WiFiClient.h>
#include <esp_timer.h>

BackendClient::BackendClient(
    ConfigManager& configManager,
    WiFiManagerService& wifiManager,
    RTCManager& rtcManager,
    ValveController& valveController,
    WateringRunJournal& runJournal
) :
    configManager(configManager),
    wifiManager(wifiManager),
    rtcManager(rtcManager),
    valveController(valveController),
    runJournal(runJournal) {
}

void BackendClient::begin() {
    nextPollIntervalMs =
        configManager.getTypedConfig().heartbeatIntervalSeconds * 1000UL;
    Serial.println("[BackendClient] Initialized");
}

void BackendClient::update() {
    if (!wifiManager.isConnected() ||
        strlen(AppConfig::BACKEND_BASE_URL) == 0 ||
        strlen(AppConfig::DEVICE_TOKEN) == 0) {
        return;
    }

    // Do not start a network call when the valve is within 3s of closing
    if (valveController.isCommandedOpen() &&
        valveController.getRemainingSeconds() <= 3) {
        return;
    }

    bool hasRunBacklog = runJournal.hasPendingRuns();
    if (hasRunBacklog && !hadRunBacklog && nextPollIntervalMs > 1500) {
        nextPollIntervalMs = 1500;
    }
    hadRunBacklog = hasRunBacklog;

    unsigned long now = millis();
    if (lastPollAt != 0 && (now - lastPollAt) < nextPollIntervalMs) {
        return;
    }

    lastPollAt = now;
    nextPollIntervalMs =
        configManager.getTypedConfig().heartbeatIntervalSeconds * 1000UL;

    sendHeartbeat();
}

void BackendClient::sendHeartbeat() {
    valveController.update();

    const IrrigationConfig& config = configManager.getTypedConfig();

    JsonDocument doc;
    doc["deviceId"] = AppConfig::DEVICE_ID;
    doc["firmwareVersion"] = AppConfig::FIRMWARE_VERSION;
    doc["hardwareVersion"] = AppConfig::HARDWARE_VERSION;
    doc["uptimeSeconds"] = (uint64_t)(esp_timer_get_time() / 1000000ULL);
    doc["configVersion"] = config.configVersion;
    doc["enabled"] = config.enabled;

    JsonObject network = doc["network"].to<JsonObject>();
    network["connected"] = true;
    network["ipAddress"] = wifiManager.getIPAddress();
    network["ssid"] = wifiManager.getSSID();
    network["signalStrength"] = wifiManager.getSignalStrength();

    String rtcDateTime = rtcManager.getFormattedDateTime();
    bool timeValid = rtcManager.isTimeValid() && rtcDateTime.length() > 0;
    JsonObject rtc = doc["rtc"].to<JsonObject>();
    rtc["available"] = rtcManager.isAvailable();
    rtc["timeValid"] = timeValid;
    rtc["timezone"] = AppConfig::TIMEZONE;
    if (timeValid) {
        rtc["dateTime"] = rtcDateTime;
    } else {
        rtc["dateTime"] = nullptr;
    }

    bool active = valveController.isCommandedOpen();
    JsonObject watering = doc["watering"].to<JsonObject>();
    watering["active"] = active;
    watering["valveCommandedOpen"] = active;
    watering["mode"] = valveController.getWateringModeName();
    if (valveController.getWateringMode() == WateringMode::SCHEDULED) {
        watering["scheduleId"] = valveController.getActiveScheduleId();
    } else {
        watering["scheduleId"] = nullptr;
    }
    watering["durationSeconds"] = valveController.getDurationSeconds();
    watering["elapsedSeconds"] = valveController.getElapsedSeconds();
    watering["remainingSeconds"] = valveController.getRemainingSeconds();
    runJournal.appendReport(doc["wateringRunLog"].to<JsonObject>());

    if (hasPendingSyncResult) {
        JsonObject sync = doc["configSyncResult"].to<JsonObject>();
        sync["configVersion"] = lastSyncVersion;
        sync["applied"] = lastSyncApplied;
        if (lastSyncError.length() > 0) {
            sync["error"] = lastSyncError;
        } else {
            sync["error"] = nullptr;
        }
    }

    String payload;
    serializeJson(doc, payload);

    WiFiClient client;
    HTTPClient http;
    String url = String(AppConfig::BACKEND_BASE_URL) + "/api/device/heartbeat";

    http.setConnectTimeout(AppConfig::BACKEND_HTTP_TIMEOUT_MS);
    http.setTimeout(AppConfig::BACKEND_HTTP_TIMEOUT_MS);

    if (!http.begin(client, url)) {
        Serial.println("[BackendClient] Failed to initialize HTTP client");
        return;
    }

    http.addHeader("Content-Type", "application/json");
    http.addHeader("X-Device-Token", AppConfig::DEVICE_TOKEN);

    int statusCode = http.POST(payload);
    if (statusCode == 200) {
        hasPendingSyncResult = false;
        lastSyncError = "";
        String responseBody = http.getString();
        http.end();
        processHeartbeatResponse(responseBody);
        return;
    }

    Serial.printf("[BackendClient] Heartbeat HTTP %d\n", statusCode);
    http.end();
}

void BackendClient::processHeartbeatResponse(const String& body) {
    JsonDocument doc;
    DeserializationError err = deserializeJson(doc, body);
    if (err) {
        Serial.println("[BackendClient] Invalid heartbeat response JSON");
        return;
    }

    if (doc["desiredConfig"].is<JsonObject>()) {
        applyDesiredConfig(doc["desiredConfig"].as<JsonObject>());
    }

    if (runJournal.acknowledge(doc["wateringRunAcks"].as<JsonArrayConst>()) && runJournal.hasPendingRuns()
        && nextPollIntervalMs > 1500) {
        nextPollIntervalMs = 1500;
    }

    if (doc["pendingCommands"].is<JsonArray>()) {
        JsonArray commands = doc["pendingCommands"].as<JsonArray>();
        for (JsonObject cmd : commands) {
            executeCommand(cmd);
        }
    }
}

void BackendClient::applyDesiredConfig(JsonObject desiredConfig) {
    int version = desiredConfig["configVersion"] | 0;
    if (version <= configManager.getConfigVersion()) {
        return;
    }

    String configJson;
    serializeJson(desiredConfig, configJson);

    String error;
    ConfigResult result = configManager.updateConfig(configJson, error);

    hasPendingSyncResult = true;
    lastSyncVersion = version;
    lastSyncApplied = (result == ConfigResult::SUCCESS);
    lastSyncError = lastSyncApplied ? "" : error;

    if (lastSyncApplied) {
        Serial.printf("[BackendClient] Applied config v%d\n", version);
        // Report applied status back quickly so UI updates promptly
        nextPollIntervalMs = 1500;
    } else {
        Serial.printf("[BackendClient] Config v%d rejected: %s\n", version, error.c_str());
    }
}

void BackendClient::executeCommand(JsonObject command) {
    if (!command["commandId"].is<const char*>() ||
        !command["type"].is<const char*>()) {
        return;
    }

    String commandId = command["commandId"].as<String>();
    String type = command["type"].as<String>();

    if (type == "OPEN_VALVE") {
        uint32_t duration = command["durationSeconds"] | 0;
        const IrrigationConfig& cfg = configManager.getTypedConfig();

        if (!cfg.enabled) {
            sendCommandAck(commandId, "REJECTED", "Watering is disabled");
            return;
        }
        if (duration == 0 ||
            duration > cfg.maxWateringDurationSeconds ||
            duration > AppConfig::MAX_DURATION) {
            sendCommandAck(commandId, "REJECTED", "Duration exceeds allowed watering limit");
            return;
        }
        DateTime now;
        if (!rtcManager.getDateTime(now)) {
            sendCommandAck(commandId, "REJECTED", "RTC time is unavailable or invalid");
            return;
        }
        if (valveController.isCommandedOpen()) {
            sendCommandAck(commandId, "REJECTED", "Watering already in progress");
            return;
        }
        if (!valveController.open(duration, WateringMode::MANUAL)) {
            sendCommandAck(commandId, "FAILED", "Failed to start watering");
            return;
        }
        sendCommandAck(commandId, "ACKED", "Manual watering started");
        return;
    }

    if (type == "CLOSE_VALVE") {
        bool wasOpen = valveController.isCommandedOpen();
        valveController.close();
        sendCommandAck(
            commandId,
            "ACKED",
            wasOpen ? "Watering stopped" : "Valve already commanded closed"
        );
        return;
    }

    if (type == "SYNC_RTC") {
        if (valveController.isCommandedOpen()) {
            sendCommandAck(commandId, "REJECTED", "Cannot sync RTC while watering is active");
            return;
        }
        if (!command["dateTime"].is<const char*>()) {
            sendCommandAck(commandId, "REJECTED", "dateTime missing in SYNC_RTC command");
            return;
        }
        String dt = command["dateTime"].as<String>();
        String error;
        if (!rtcManager.setDateTime(dt, error)) {
            sendCommandAck(commandId, "REJECTED", error);
            return;
        }
        sendCommandAck(commandId, "ACKED", "RTC time synchronized");
        return;
    }

    sendCommandAck(commandId, "REJECTED", "Unsupported command type");
}

void BackendClient::sendCommandAck(
    const String& commandId,
    const char* status,
    const String& message
) {
    JsonDocument doc;
    doc["status"] = status;
    doc["message"] = message;
    doc["valveCommandedOpen"] = valveController.isCommandedOpen();
    String rtcDt = rtcManager.getFormattedDateTime();
    if (rtcDt.length() > 0) {
        doc["rtcDateTime"] = rtcDt;
    }

    String payload;
    serializeJson(doc, payload);

    WiFiClient client;
    HTTPClient http;
    String url = String(AppConfig::BACKEND_BASE_URL) +
        "/api/device/commands/" + commandId + "/ack";

    http.setConnectTimeout(AppConfig::BACKEND_HTTP_TIMEOUT_MS);
    http.setTimeout(AppConfig::BACKEND_HTTP_TIMEOUT_MS);

    if (!http.begin(client, url)) {
        return;
    }
    http.addHeader("Content-Type", "application/json");
    http.addHeader("X-Device-Token", AppConfig::DEVICE_TOKEN);

    int code = http.POST(payload);
    Serial.printf(
        "[BackendClient] Command %s -> %s (HTTP %d)\n",
        commandId.c_str(),
        status,
        code
    );
    http.end();
}
