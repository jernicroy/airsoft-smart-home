
#ifndef IRRIGATION_CONFIG_MANAGER_H
#define IRRIGATION_CONFIG_MANAGER_H

#include <Arduino.h>
#include <ArduinoJson.h>
#include <Preferences.h>
#include "IrrigationConfig.h"

enum class ConfigResult {
    SUCCESS,
    INVALID_CONFIG,
    PAYLOAD_TOO_LARGE,
    STORAGE_ERROR
};

class ConfigManager {

public:
    void begin();

    const String& getConfig() const;

    const IrrigationConfig& getTypedConfig() const;

    int getConfigVersion() const;

    bool isEnabled() const;
    

    ConfigResult updateConfig(
        const String& json,
        String& error
    );

private:
    Preferences preferences;

    String currentConfig;

    void loadConfig();

    String getDefaultConfig() const;

    IrrigationConfig typedConfig;

    bool parseTypedConfig(
        const String& json,
        IrrigationConfig& result
    );

    bool saveConfig(const String& json);

    bool validateConfig(
        JsonDocument& doc,
        String& error
    );

    bool isValidTime(const String& time);

};

#endif
