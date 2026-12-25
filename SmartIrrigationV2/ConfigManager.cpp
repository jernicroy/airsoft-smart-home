
#include "ConfigManager.h"
#include "AppConfig.h"



const IrrigationConfig&
ConfigManager::getTypedConfig() const {

    return typedConfig;
}

// ===============================
// Initialization
// ===============================

void ConfigManager::begin() {

    Serial.println("[ConfigManager] Initializing");

    loadConfig();

    if (!parseTypedConfig(
            currentConfig, typedConfig)) {

        Serial.println(
            "[ConfigManager] Using default configuration"
        );

        currentConfig = getDefaultConfig();

        typedConfig = IrrigationConfig{};

        if (!parseTypedConfig(
                currentConfig, typedConfig)) {

            Serial.println(
                "[ConfigManager] Configuration initialization failed"
            );

            return;
        }
    }

    Serial.print("[ConfigManager] Version: ");
    Serial.println(getConfigVersion());

    Serial.print("[ConfigManager] Enabled: ");
    Serial.println(isEnabled() ? "true" : "false");

    Serial.print("[ConfigManager] Schedule count: ");
    Serial.println(typedConfig.scheduleCount);
}


// ===============================
// Default Configuration
// ===============================

String ConfigManager::getDefaultConfig() const {

    JsonDocument doc;

    doc["deviceId"] = AppConfig::DEVICE_ID;
    doc["configVersion"] = 1;
    doc["enabled"] = false;

    doc["maxWateringDurationSeconds"] =
        AppConfig::MAX_DURATION;

    doc["heartbeatIntervalSeconds"] = 60;

    JsonArray schedules =
        doc["schedules"].to<JsonArray>();

    JsonObject schedule =
        schedules.add<JsonObject>();

    schedule["id"] = 1;
    schedule["startTime"] = "06:00";
    schedule["durationSeconds"] = 300;
    schedule["enabled"] = true;

    String output;

    serializeJson(doc, output);

    return output;
}

// ===============================
// Load Configuration
// ===============================

void ConfigManager::loadConfig() {

    currentConfig = getDefaultConfig();

    if (!preferences.begin(
            AppConfig::NVS_NAMESPACE, true)) {

        Serial.println(
            "[ConfigManager] No saved configuration"
        );

        return;
    }

    String savedConfig = preferences.getString(
        AppConfig::NVS_CONFIG_KEY, ""
    );

    preferences.end();

    JsonDocument doc;
    String error;

    if (savedConfig.length() > 0 &&
        savedConfig.length() <=
            AppConfig::MAX_CONFIG_SIZE &&
        !deserializeJson(doc, savedConfig) &&
        validateConfig(doc, error)) {

        currentConfig = savedConfig;

        Serial.println(
            "[ConfigManager] Configuration loaded from NVS"
        );

    } else {

        Serial.println(
            "[ConfigManager] Using disabled default configuration"
        );
    }
}

// ===============================
// Save Configuration
// ===============================

bool ConfigManager::saveConfig(
    const String& json
) {

    if (!preferences.begin(
            AppConfig::NVS_NAMESPACE, false)) {

        return false;
    }

    size_t bytesWritten = preferences.putString(
        AppConfig::NVS_CONFIG_KEY,
        json
    );

    preferences.end();

    return bytesWritten == json.length();
}

// ===============================
// Validate Time
// ===============================

bool ConfigManager::isValidTime(
    const String& time
) {

    if (time.length() != 5 || time[2] != ':') {
        return false;
    }

    if (!isDigit(time[0]) ||
        !isDigit(time[1]) ||
        !isDigit(time[3]) ||
        !isDigit(time[4])) {

        return false;
    }

    int hour = time.substring(0, 2).toInt();
    int minute = time.substring(3, 5).toInt();

    return hour >= 0 && hour <= 23 &&
           minute >= 0 && minute <= 59;
}

// ===============================
// Validate Configuration
// ===============================

bool ConfigManager::validateConfig(
    JsonDocument& doc,
    String& error
) {

    if (!doc.is<JsonObject>()) {

        error = "Configuration must be a JSON object";
        return false;
    }

    if (!doc["deviceId"].is<const char*>() ||
        doc["deviceId"].as<String>() !=
            AppConfig::DEVICE_ID) {

        error = "Invalid device ID";
        return false;
    }

    if (!doc["configVersion"].is<int>() ||
        doc["configVersion"].as<int>() < 1) {

        error = "Invalid configuration version";
        return false;
    }

    if (!doc["enabled"].is<bool>()) {

        error = "Enabled must be a boolean";
        return false;
    }

    if (!doc["maxWateringDurationSeconds"].is<int>()) {

        error = "Maximum duration is required";
        return false;
    }

    int maxDuration =
        doc["maxWateringDurationSeconds"].as<int>();

    if (maxDuration <= 0 ||
        maxDuration > AppConfig::MAX_DURATION) {

        error = "Invalid maximum watering duration";
        return false;
    }

    if (!doc["heartbeatIntervalSeconds"].is<int>() ||
        doc["heartbeatIntervalSeconds"].as<int>() < 10 ||
        doc["heartbeatIntervalSeconds"].as<int>() > 3600) {

        error = "Invalid heartbeat interval";
        return false;
    }

    if (!doc["schedules"].is<JsonArray>()) {

        error = "Schedules must be an array";
        return false;
    }

    JsonArray schedules =
        doc["schedules"].as<JsonArray>();

    if (schedules.size() > AppConfig::MAX_SCHEDULES) {

        error = "Maximum 10 schedules allowed";
        return false;
    }

    int ids[AppConfig::MAX_SCHEDULES];
    int count = 0;

    for (JsonVariant schedule : schedules) {

        if (!schedule.is<JsonObject>() ||
            !schedule["id"].is<int>() ||
            schedule["id"].as<int>() <= 0 ||
            !schedule["enabled"].is<bool>() ||
            !schedule["startTime"].is<const char*>() ||
            !schedule["durationSeconds"].is<int>()) {

            error = "Invalid schedule fields";
            return false;
        }

        int id = schedule["id"].as<int>();

        for (int i = 0; i < count; i++) {

            if (ids[i] == id) {

                error = "Duplicate schedule ID";
                return false;
            }
        }

        ids[count++] = id;

        String startTime =
            schedule["startTime"].as<String>();

        int duration =
            schedule["durationSeconds"].as<int>();

        if (!isValidTime(startTime)) {

            error = "Invalid schedule start time";
            return false;
        }

        if (duration <= 0 || duration > maxDuration) {

            error = "Invalid watering duration";
            return false;
        }
    }

    return true;
}

// ===============================
// Update Configuration
// ===============================


ConfigResult ConfigManager::updateConfig(
    const String& json,
    String& error
) {

    error = "";

    if (json.length() > AppConfig::MAX_CONFIG_SIZE) {

        error = "Configuration too large";

        return ConfigResult::PAYLOAD_TOO_LARGE;
    }

    JsonDocument doc;

    if (deserializeJson(doc, json)) {

        error = "Invalid JSON";

        return ConfigResult::INVALID_CONFIG;
    }

    if (!validateConfig(doc, error)) {

        return ConfigResult::INVALID_CONFIG;
    }

    String newConfig;

    serializeJson(doc, newConfig);

    // NVS string limit includes the null terminator
    if (newConfig.length() > 3999) {

        error = "Configuration exceeds NVS storage limit";

        return ConfigResult::PAYLOAD_TOO_LARGE;
    }

    IrrigationConfig newTypedConfig;

    if (!parseTypedConfig(
            newConfig, newTypedConfig)) {

        error = "Failed to parse typed configuration";

        return ConfigResult::INVALID_CONFIG;
    }

    if (newConfig != currentConfig) {

        if (!saveConfig(newConfig)) {

            error = "Failed to save configuration";

            return ConfigResult::STORAGE_ERROR;
        }

        currentConfig = newConfig;

        typedConfig = newTypedConfig;

        Serial.println(
            "[ConfigManager] Configuration updated"
        );
    }

    return ConfigResult::SUCCESS;
}


// ===============================
// Get Configuration
// ===============================

const String& ConfigManager::getConfig() const {

    return currentConfig;
}

// ===============================
// Get Configuration Version
// ===============================

int ConfigManager::getConfigVersion() const {

    return typedConfig.configVersion;
}


// ===============================
// Get Enabled Status
// ===============================

bool ConfigManager::isEnabled() const {

    return typedConfig.enabled;
}


bool ConfigManager::parseTypedConfig(
    const String& json,
    IrrigationConfig& result
) {

    JsonDocument doc;

    if (deserializeJson(doc, json)) {
        return false;
    }

    String error;

    if (!validateConfig(doc, error)) {
        return false;
    }

    IrrigationConfig config;

    config.configVersion =
        doc["configVersion"].as<int>();

    config.enabled =
        doc["enabled"].as<bool>();

    config.maxWateringDurationSeconds =
        doc["maxWateringDurationSeconds"].as<uint32_t>();

    config.heartbeatIntervalSeconds =
        doc["heartbeatIntervalSeconds"].as<uint32_t>();

    JsonArray schedules =
        doc["schedules"].as<JsonArray>();

    for (JsonObject schedule : schedules) {

        WateringSchedule& item =
            config.schedules[config.scheduleCount];

        item.id =
            schedule["id"].as<int>();

        item.enabled =
            schedule["enabled"].as<bool>();

        item.durationSeconds =
            schedule["durationSeconds"].as<uint32_t>();

        String startTime =
            schedule["startTime"].as<String>();

        item.hour =
            startTime.substring(0, 2).toInt();

        item.minute =
            startTime.substring(3, 5).toInt();

        config.scheduleCount++;
    }

    result = config;

    return true;
}


