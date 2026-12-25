
#include "DiagnosticsManager.h"
#include "AppConfig.h"

#include <esp_system.h>
#include <esp_timer.h>
#include <nvs.h>

DiagnosticsManager::DiagnosticsManager(
    RTCManager& rtcManager,
    ValveController& valveController,
    WiFiManagerService& wifiManager
) :
    rtcManager(rtcManager),
    valveController(valveController),
    wifiManager(wifiManager) {
}

void DiagnosticsManager::begin() {

    Serial.println(
        "[DiagnosticsManager] Initialized"
    );
}



void DiagnosticsManager::collectSystem(
    JsonObject system
) {

    system["chipModel"] =
        ESP.getChipModel();

    system["chipRevision"] =
        ESP.getChipRevision();

    system["cpuCores"] =
        ESP.getChipCores();

    system["cpuFrequencyMHz"] =
        ESP.getCpuFreqMHz();

    system["sdkVersion"] =
        ESP.getSdkVersion();

    system["uptimeSeconds"] =
        (uint64_t)(
            esp_timer_get_time() / 1000000ULL
        );

    system["resetReason"] =
        getResetReason();
}




void DiagnosticsManager::collectMemory(
    JsonObject memory
) {

    uint32_t totalHeap = ESP.getHeapSize();

    uint32_t freeHeap = ESP.getFreeHeap();

    uint32_t usedHeap =
        totalHeap >= freeHeap
        ? totalHeap - freeHeap
        : 0;

    memory["totalHeapBytes"] = totalHeap;

    memory["freeHeapBytes"] = freeHeap;

    memory["usedHeapBytes"] = usedHeap;

    memory["minimumFreeHeapBytes"] =
        ESP.getMinFreeHeap();

    memory["largestFreeBlockBytes"] =
        ESP.getMaxAllocHeap();

    if (totalHeap > 0) {

        memory["heapUsagePercentage"] =
            (usedHeap * 100.0) / totalHeap;

    } else {

        memory["heapUsagePercentage"] = nullptr;
    }

    memory["psramAvailable"] =
        ESP.getPsramSize() > 0;

    memory["totalPsramBytes"] =
        ESP.getPsramSize();

    memory["freePsramBytes"] =
        ESP.getFreePsram();
}



void DiagnosticsManager::collectStorage(
    JsonObject storage
) {

    storage["flashSizeBytes"] =
        ESP.getFlashChipSize();

    storage["flashSpeedHz"] =
        ESP.getFlashChipSpeed();

    storage["sketchSizeBytes"] =
        ESP.getSketchSize();

    storage["freeSketchSpaceBytes"] =
        ESP.getFreeSketchSpace();

    JsonObject nvs =
        storage["nvs"].to<JsonObject>();

    nvs_stats_t stats = {};

    esp_err_t result =
        nvs_get_stats(nullptr, &stats);

    nvs["available"] = result == ESP_OK;

    if (result == ESP_OK) {

        nvs["usedEntries"] =
            stats.used_entries;

        nvs["freeEntries"] =
            stats.free_entries;

        nvs["totalEntries"] =
            stats.total_entries;

        nvs["namespaceCount"] =
            stats.namespace_count;

        if (stats.total_entries > 0) {

            nvs["usagePercentage"] =
                (stats.used_entries * 100.0) /
                stats.total_entries;

        } else {

            nvs["usagePercentage"] = nullptr;
        }

    } else {

        nvs["errorCode"] = (int)result;
    }
}



void DiagnosticsManager::collectNetwork(
    JsonObject network
) {

    bool connected =
        wifiManager.isConnected();

    network["connected"] = connected;

    network["macAddress"] =
        wifiManager.getMacAddress();

    if (connected) {

        network["ssid"] =
            wifiManager.getSSID();

        network["ipAddress"] =
            wifiManager.getIPAddress();

        network["signalStrength"] =
            wifiManager.getSignalStrength();

    } else {

        network["ssid"] = nullptr;

        network["ipAddress"] = nullptr;

        network["signalStrength"] = nullptr;
    }
}



void DiagnosticsManager::collectComponents(
    JsonObject components
) {

    // ===============================
    // RTC Module
    // ===============================

    JsonObject rtc =
        components["rtc"].to<JsonObject>();

    String dateTime =
        rtcManager.getFormattedDateTime();

    bool rtcAvailable =
        rtcManager.isAvailable();

    bool timeValid =
        rtcManager.isTimeValid() &&
        dateTime.length() > 0;

    rtc["model"] = AppConfig::RTC_MODEL;

    rtc["interface"] = "I2C";

    rtc["address"] = "0x68";

    rtc["sdaPin"] = AppConfig::SDA_PIN;

    rtc["sclPin"] = AppConfig::SCL_PIN;

    rtc["connected"] = rtcAvailable;

    rtc["timeValid"] = timeValid;

    rtc["timezone"] = AppConfig::TIMEZONE;

    if (timeValid) {

        rtc["dateTime"] = dateTime;

    } else {

        rtc["dateTime"] = nullptr;
    }

    float temperature;

    if (rtcManager.getTemperature(temperature)) {

        rtc["temperatureCelsius"] = temperature;

    } else {

        rtc["temperatureCelsius"] = nullptr;
    }

    rtc["batteryMonitoringAvailable"] = false;

    rtc["status"] = !rtcAvailable
        ? "DISCONNECTED"
        : timeValid
            ? "HEALTHY"
            : "INVALID_TIME";

    // ===============================
    // Relay Module
    // ===============================

    valveController.update();

    bool active =
        valveController.isCommandedOpen();

    JsonObject relay =
        components["relay"].to<JsonObject>();

    relay["type"] = "SINGLE_CHANNEL";

    relay["ratedVoltage"] =
        AppConfig::RELAY_RATED_VOLTAGE;

    relay["gpioPin"] =
        AppConfig::RELAY_PIN;

    relay["triggerMode"] = "ACTIVE_LOW";

    relay["gpioLevel"] =
        digitalRead(AppConfig::RELAY_PIN);

    relay["commandedState"] =
        active ? "ON" : "OFF";

    relay["physicalFeedbackAvailable"] = false;

    relay["status"] = "UNVERIFIED";

    // ===============================
    // Solenoid Valve
    // ===============================

    JsonObject valve =
        components["solenoidValve"].to<JsonObject>();

    valve["type"] = "NORMALLY_CLOSED";

    valve["ratedVoltage"] =
        AppConfig::SOLENOID_RATED_VOLTAGE;

    valve["ratedPowerWatts"] =
        AppConfig::SOLENOID_POWER_WATTS;

    valve["nominalCurrentAmps"] =
        (float)AppConfig::SOLENOID_POWER_WATTS /
        AppConfig::SOLENOID_RATED_VOLTAGE;

    valve["commandedState"] =
        active ? "OPEN" : "CLOSED";

    valve["wateringMode"] =
        valveController.getWateringModeName();

    valve["physicalFeedbackAvailable"] = false;

    valve["flowMonitoringAvailable"] = false;

    valve["status"] = "UNVERIFIED";

    // ===============================
    // Power Supply
    // ===============================

    JsonObject power =
        components["powerSupply"].to<JsonObject>();

    power["ratedVoltage"] =
        AppConfig::POWER_SUPPLY_VOLTAGE;

    power["ratedCurrentAmps"] =
        AppConfig::POWER_SUPPLY_CURRENT;

    power["measuredVoltage"] = nullptr;

    power["measuredCurrentAmps"] = nullptr;

    power["monitoringAvailable"] = false;

    power["status"] = "UNKNOWN";
}



const char* DiagnosticsManager::getResetReason() const {

    switch (esp_reset_reason()) {

        case ESP_RST_POWERON:
            return "POWER_ON";

        case ESP_RST_EXT:
            return "EXTERNAL_RESET";

        case ESP_RST_SW:
            return "SOFTWARE_RESET";

        case ESP_RST_PANIC:
            return "SYSTEM_PANIC";

        case ESP_RST_INT_WDT:
            return "INTERRUPT_WATCHDOG";

        case ESP_RST_TASK_WDT:
            return "TASK_WATCHDOG";

        case ESP_RST_WDT:
            return "WATCHDOG_RESET";

        case ESP_RST_DEEPSLEEP:
            return "DEEP_SLEEP_WAKEUP";

        case ESP_RST_BROWNOUT:
            return "BROWNOUT";

        case ESP_RST_SDIO:
            return "SDIO_RESET";

        default:
            return "UNKNOWN";
    }
}



void DiagnosticsManager::collect(
    JsonDocument& doc
) {

    doc.clear();

    doc["deviceId"] =
        AppConfig::DEVICE_ID;

    doc["firmwareVersion"] =
        AppConfig::FIRMWARE_VERSION;

    doc["hardwareVersion"] =
        AppConfig::HARDWARE_VERSION;

    doc["status"] = "OPERATIONAL";

    collectSystem(
        doc["system"].to<JsonObject>()
    );

    collectMemory(
        doc["memory"].to<JsonObject>()
    );

    collectStorage(
        doc["storage"].to<JsonObject>()
    );

    collectNetwork(
        doc["network"].to<JsonObject>()
    );

    collectComponents(
        doc["components"].to<JsonObject>()
    );
}
