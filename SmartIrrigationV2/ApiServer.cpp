
#include "ApiServer.h"
#include "AppConfig.h"
#include <ArduinoJson.h>
#include <esp_timer.h>

// ===============================
// Constructor
// ===============================

ApiServer::ApiServer(
    ConfigManager& configManager,
    WiFiManagerService& wifiManager,
    RTCManager& rtcManager,
    ValveController& valveController,
    DiagnosticsManager& diagnosticsManager
) :
    server(AppConfig::SERVER_PORT),
    configManager(configManager),
    wifiManager(wifiManager),
    rtcManager(rtcManager),
    valveController(valveController),
    diagnosticsManager(diagnosticsManager) {
}

// ===============================
// Initialization
// ===============================

void ApiServer::begin() {

    registerRoutes();

    Serial.println("[ApiServer] Routes registered");
}

// ===============================
// Register API Routes
// ===============================

void ApiServer::registerRoutes() {

    server.on(
        "/api/health",
        HTTP_GET,
        [this]() {
            handleHealth();
        }
    );

    server.on(
        "/api/config",
        HTTP_GET,
        [this]() {
            handleGetConfig();
        }
    );

    server.on(
        "/api/config",
        HTTP_PUT,
        [this]() {
            handleUpdateConfig();
        }
    );

    server.onNotFound(
        [this]() {
            handleNotFound();
        }
    );

    server.on(
        "/api/rtc",
        HTTP_GET,
        [this]() {
            handleGetRTC();
        }
    );

    server.on(
        "/api/rtc",
        HTTP_PUT,
        [this]() {
            handleUpdateRTC();
        }
    );

    server.on(
        "/api/valve/open",
        HTTP_POST,
        [this]() {
            handleOpenValve();
        }
    );

    server.on(
        "/api/valve/close",
        HTTP_POST,
        [this]() {
            handleCloseValve();
        }
    );

    server.on(
        "/api/status",
        HTTP_GET,
        [this]() {
            handleGetStatus();
        }
    );

    server.on(
        "/api/diagnostics",
        HTTP_GET,
        [this]() {
            handleGetDiagnostics();
        }
    );
}

// ===============================
// Server Lifecycle
// ===============================

void ApiServer::update() {

    if (wifiManager.isConnected()) {

        if (!started) {

            server.begin();

            started = true;

            Serial.println(
                "[ApiServer] REST API server started"
            );

            Serial.print("[ApiServer] URL: http://");
            Serial.println(
                wifiManager.getIPAddress()
            );
        }

        server.handleClient();

    } else {

        if (started) {

            server.stop();

            started = false;

            Serial.println(
                "[ApiServer] REST API server stopped"
            );
        }
    }
}

// ===============================
// GET /api/health
// ===============================

void ApiServer::handleHealth() {

    JsonDocument response;

    response["deviceId"] = AppConfig::DEVICE_ID;
    response["status"] = "UP";
    response["ipAddress"] =
        wifiManager.getIPAddress();

    String output;

    serializeJson(response, output);

    server.send(
        200,
        "application/json",
        output
    );
}

// ===============================
// GET /api/config
// ===============================

void ApiServer::handleGetConfig() {

    server.send(
        200,
        "application/json",
        configManager.getConfig()
    );
}

// ===============================
// PUT /api/config
// ===============================

void ApiServer::handleUpdateConfig() {

    if (!server.hasArg("plain")) {

        sendError(400, "Request body is required");
        return;
    }

    String body = server.arg("plain");
    String error;

    ConfigResult result =
        configManager.updateConfig(body, error);

    switch (result) {

        case ConfigResult::INVALID_CONFIG:

            sendError(400, error);
            return;

        case ConfigResult::PAYLOAD_TOO_LARGE:

            sendError(413, error);
            return;

        case ConfigResult::STORAGE_ERROR:

            sendError(500, error);
            return;

        case ConfigResult::SUCCESS:

            break;

        default:

            sendError(500, "Unexpected error");
            return;
    }

    JsonDocument response;

    response["status"] = "SUCCESS";
    response["message"] = "Configuration saved";

    response["configVersion"] =
        configManager.getConfigVersion();

    String output;

    serializeJson(response, output);

    server.send(
        200,
        "application/json",
        output
    );
}

// ===============================
// Error Response
// ===============================

void ApiServer::sendError(
    int statusCode,
    const String& message
) {

    JsonDocument response;

    response["status"] = "ERROR";
    response["message"] = message;

    String output;

    serializeJson(response, output);

    server.send(
        statusCode,
        "application/json",
        output
    );
}

// ===============================
// Unknown Endpoint
// ===============================

void ApiServer::handleNotFound() {

    sendError(404, "Endpoint not found");
}


// ===============================
// GET RTC Methods
// ===============================

void ApiServer::handleGetRTC() {

    String dateTime =
        rtcManager.getFormattedDateTime();

    JsonDocument response;

    response["deviceId"] =
        AppConfig::DEVICE_ID;

    response["rtcAvailable"] =
        rtcManager.isAvailable();

    response["timeValid"] =
        rtcManager.isTimeValid();

    response["timezone"] =
        AppConfig::TIMEZONE;

    if (dateTime.length() > 0) {

        response["dateTime"] = dateTime;

    } else {

        response["dateTime"] = nullptr;
    }

    String output;

    serializeJson(response, output);

    server.send(
        200,
        "application/json",
        output
    );
}

// ===============================
// PUT RTC Time Update Methods
// ===============================


void ApiServer::handleUpdateRTC() {

    if (!server.hasArg("plain")) {

        sendError(400, "Request body is required");
        return;
    }

    String body = server.arg("plain");

    if (body.length() > 256) {

        sendError(413, "Request body too large");
        return;
    }

    JsonDocument doc;

    if (deserializeJson(doc, body)) {

        sendError(400, "Invalid JSON");
        return;
    }

    if (!doc["dateTime"].is<const char*>()) {

        sendError(400, "dateTime is required");
        return;
    }

    String dateTime =
        doc["dateTime"].as<String>();

    String error;

    if (!rtcManager.setDateTime(
            dateTime, error)) {

        int statusCode = 500;

        if (error.startsWith("Invalid")) {

            statusCode = 400;

        } else if (!rtcManager.isAvailable()) {

            statusCode = 503;
        }

        sendError(statusCode, error);

        return;
    }

    JsonDocument response;

    response["status"] = "SUCCESS";

    response["message"] =
        "RTC time synchronized";

    response["dateTime"] =
        rtcManager.getFormattedDateTime();

    response["timezone"] =
        AppConfig::TIMEZONE;

    String output;

    serializeJson(response, output);

    server.send(
        200,
        "application/json",
        output
    );
}


void ApiServer::handleOpenValve() {

    if (!server.hasArg("plain")) {

        sendError(400, "Request body is required");

        return;
    }

    String body = server.arg("plain");

    if (body.length() > 256) {

        sendError(413, "Request body too large");

        return;
    }

    JsonDocument doc;

    if (deserializeJson(doc, body)) {

        sendError(400, "Invalid JSON");

        return;
    }

    if (!doc["durationSeconds"].is<uint32_t>()) {

        sendError(400, "Invalid durationSeconds");

        return;
    }

    uint32_t duration =
        doc["durationSeconds"].as<uint32_t>();

    const IrrigationConfig& config =
        configManager.getTypedConfig();

    // Check whether watering is enabled

    if (!config.enabled) {

        sendError(409, "Watering is disabled");

        return;
    }

    // Validate watering duration

    if (duration == 0 ||
        duration > config.maxWateringDurationSeconds ||
        duration > AppConfig::MAX_DURATION) {

        sendError(
            400,
            "Duration exceeds allowed watering limit"
        );

        return;
    }

    // Prevent watering when RTC is invalid

    DateTime now;

    if (!rtcManager.getDateTime(now)) {

        sendError(503, "RTC time is unavailable or invalid");

        return;
    }

    // Prevent overlapping watering cycles

    if (valveController.isCommandedOpen()) {

        sendError(409, "Watering already in progress");

        return;
    }

    // Start manual watering

    if (!valveController.open(
        duration,
        WateringMode::MANUAL)) {

        sendError(500, "Failed to start watering");

        return;
    }

    Serial.printf(
        "[ApiServer] Manual watering started for %lu seconds\n",
        (unsigned long)duration
    );

    JsonDocument response;

    response["status"] = "SUCCESS";

    response["message"] = "Manual watering started";

    response["deviceId"] = AppConfig::DEVICE_ID;

    response["valveCommandedOpen"] = true;

    response["durationSeconds"] = duration;

    String json;

    serializeJson(response, json);

    server.send(200, "application/json", json);
}



void ApiServer::handleCloseValve() {

    bool wasOpen =
        valveController.isCommandedOpen();

    // Always allow closing the valve

    valveController.close();

    Serial.println(
        "[ApiServer] Manual close requested"
    );

    JsonDocument response;

    response["status"] = "SUCCESS";

    response["deviceId"] = AppConfig::DEVICE_ID;

    response["valveCommandedOpen"] = false;

    response["message"] = wasOpen
        ? "Watering stopped"
        : "Valve already commanded closed";

    String json;

    serializeJson(response, json);

    server.send(200, "application/json", json);
}


void ApiServer::handleGetStatus() {

    JsonDocument response;

    const IrrigationConfig& config =
        configManager.getTypedConfig();

    // ===============================
    // Device information
    // ===============================

    response["deviceId"] = AppConfig::DEVICE_ID;

    response["configVersion"] = config.configVersion;

    response["enabled"] = config.enabled;

    response["uptimeSeconds"] =
        (uint64_t)(esp_timer_get_time() / 1000000ULL);

    // ===============================
    // Network information
    // ===============================

    JsonObject network =
        response["network"].to<JsonObject>();

    bool connected = wifiManager.isConnected();

    network["connected"] = connected;

    if (connected) {

        network["ipAddress"] =
            wifiManager.getIPAddress();

        network["signalStrength"] =
            wifiManager.getSignalStrength();

        network["ssid"] =
            wifiManager.getSSID();

    } else {

        network["ipAddress"] = nullptr;

        network["signalStrength"] = nullptr;

        network["ssid"] = nullptr;
    }

    // ===============================
    // RTC information
    // ===============================

    JsonObject rtc =
        response["rtc"].to<JsonObject>();

    String dateTime =
        rtcManager.getFormattedDateTime();

    rtc["available"] =
        rtcManager.isAvailable();

    rtc["timeValid"] =
        rtcManager.isTimeValid() &&
        dateTime.length() > 0;

    rtc["timezone"] = AppConfig::TIMEZONE;

    if (rtc["timeValid"].as<bool>()) {

        rtc["dateTime"] = dateTime;

    } else {

        rtc["dateTime"] = nullptr;
    }

    // ===============================
    // Watering information
    // ===============================

    valveController.update();

    JsonObject watering =
        response["watering"].to<JsonObject>();

    bool active =
        valveController.isCommandedOpen();

    watering["active"] = active;

    watering["valveCommandedOpen"] = active;

    watering["mode"] =
        valveController.getWateringModeName();

    if (valveController.getWateringMode() ==
        WateringMode::SCHEDULED) {

        watering["scheduleId"] =
            valveController.getActiveScheduleId();

    } else {

        watering["scheduleId"] = nullptr;
    }

    watering["durationSeconds"] =
        valveController.getDurationSeconds();

    watering["elapsedSeconds"] =
        valveController.getElapsedSeconds();

    watering["remainingSeconds"] =
        valveController.getRemainingSeconds();

    // ===============================
    // Send response
    // ===============================

    String json;

    serializeJson(response, json);

    server.send(
        200,
        "application/json",
        json
    );
}

void ApiServer::handleGetDiagnostics() {

    JsonDocument response;

    diagnosticsManager.collect(response);

    if (response.overflowed()) {

        sendError(
            500,
            "Insufficient memory for diagnostics"
        );

        return;
    }

    String json;

    if (serializeJson(response, json) == 0) {

        sendError(
            500,
            "Failed to serialize diagnostics"
        );

        return;
    }

    server.send(
        200,
        "application/json",
        json
    );
}
