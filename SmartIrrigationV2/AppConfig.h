
#ifndef APP_CONFIG_H
#define APP_CONFIG_H

#include "Secrets.h"

namespace AppConfig {

    // Device configuration
    constexpr char DEVICE_ID[] = "ESP-Prototype-01";

    // Wi-Fi configuration (values provided by gitignored Secrets.h)
    constexpr char WIFI_SSID[] = SECRET_WIFI_SSID;
    constexpr char WIFI_PASSWORD[] = SECRET_WIFI_PASSWORD;

    constexpr unsigned long WIFI_TIMEOUT = 20000;
    constexpr unsigned long WIFI_RETRY_INTERVAL = 30000;

    // Backend integration (values provided by gitignored Secrets.h)
    constexpr char BACKEND_BASE_URL[] = SECRET_BACKEND_BASE_URL;
    constexpr char DEVICE_TOKEN[] = SECRET_DEVICE_TOKEN;
    constexpr uint16_t BACKEND_HTTP_TIMEOUT_MS = 1800;

    // Hardware configuration
    constexpr int RELAY_PIN = 17;
    constexpr int SDA_PIN = 18;
    constexpr int SCL_PIN = 21;

    // REST API configuration
    constexpr int SERVER_PORT = 80;

    // Watering constraints
    constexpr int MAX_DURATION = 2 * 60 * 60;
    constexpr int MAX_SCHEDULES = 10;
    constexpr int MAX_CONFIG_SIZE = 4096;

    // NVS configuration
    constexpr char NVS_NAMESPACE[] = "irrigation";
    constexpr char NVS_CONFIG_KEY[] = "config";

    // RTC configuration
    constexpr char TIMEZONE[] = "Asia/Kolkata";

    constexpr int RTC_MIN_YEAR = 2026;
    constexpr int RTC_MAX_YEAR = 2099;

    constexpr unsigned long RTC_CHECK_INTERVAL = 1000;

    constexpr uint8_t RTC_I2C_ADDRESS = 0x68;

    constexpr unsigned long SCHEDULER_CHECK_INTERVAL = 1000;

    constexpr char NVS_SCHEDULER_NAMESPACE[] = "scheduler";

    constexpr char NVS_LAST_SLOT_KEY[] = "lastSlot";


    // Hard coded values... dont worry about these
    // Firmware information
    constexpr char FIRMWARE_VERSION[] = "1.2.0";
    constexpr char HARDWARE_VERSION[] = "1.0.0";

    // Hardware inventory
    constexpr char RTC_MODEL[] = "DS3231";

    constexpr int RELAY_RATED_VOLTAGE = 5;

    constexpr int SOLENOID_RATED_VOLTAGE = 12;
    constexpr int SOLENOID_POWER_WATTS = 16;

    constexpr int POWER_SUPPLY_VOLTAGE = 12;
    constexpr float POWER_SUPPLY_CURRENT = 2.0;
}

#endif
