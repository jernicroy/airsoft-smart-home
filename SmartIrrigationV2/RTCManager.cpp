
#include "RTCManager.h"
#include "AppConfig.h"

// ===============================
// Initialization
// ===============================

void RTCManager::begin() {

    Serial.println("[RTCManager] Initializing");

    Wire.begin(
        AppConfig::SDA_PIN,
        AppConfig::SCL_PIN
    );

    Wire.setTimeOut(50);

    refreshStatus();

    if (available && timeValid) {

        Serial.print("[RTCManager] Current time: ");
        Serial.println(getFormattedDateTime());

    } else {

        Serial.println(
            "[RTCManager] RTC time unavailable or invalid"
        );
    }
}

// ===============================
// Check I2C Connection
// ===============================

bool RTCManager::checkConnection() {

    Wire.beginTransmission(
        AppConfig::RTC_I2C_ADDRESS
    );

    return Wire.endTransmission() == 0;
}

// ===============================
// Refresh RTC Status
// ===============================

void RTCManager::refreshStatus() {

    bool previousAvailability = available;
    bool previousValidity = timeValid;

    if (!checkConnection()) {

        available = false;
        timeValid = false;

    } else {

        if (!available) {

            available = rtc.begin(&Wire);
        }

        if (available && !rtc.lostPower()) {

            DateTime now = rtc.now();

            timeValid =
                now.isValid() &&
                now.year() >= AppConfig::RTC_MIN_YEAR &&
                now.year() <= AppConfig::RTC_MAX_YEAR;

        } else {

            timeValid = false;
        }
    }

    if (previousAvailability != available) {

        Serial.println(
            available
                ? "[RTCManager] RTC connected"
                : "[RTCManager] RTC disconnected"
        );
    }

    if (previousValidity != timeValid) {

        Serial.println(
            timeValid
                ? "[RTCManager] Time is valid"
                : "[RTCManager] Time is invalid"
        );
    }
}

// ===============================
// Periodic Status Check
// ===============================

void RTCManager::update() {

    unsigned long now = millis();

    if (now - lastCheck >=
        AppConfig::RTC_CHECK_INTERVAL) {

        lastCheck = now;

        refreshStatus();
    }
}

// ===============================
// RTC Availability
// ===============================

bool RTCManager::isAvailable() const {

    return available;
}

// ===============================
// Time Validity
// ===============================

bool RTCManager::isTimeValid() const {

    return available && timeValid;
}

// ===============================
// Retrieve Date and Time
// ===============================

bool RTCManager::getDateTime(
    DateTime& dateTime
) {

    if (!available || !timeValid) {

        return false;
    }

    if (!checkConnection()) {

        available = false;
        timeValid = false;

        return false;
    }

    if (rtc.lostPower()) {

        timeValid = false;

        return false;
    }

    DateTime now = rtc.now();

    if (!now.isValid() ||
        now.year() < AppConfig::RTC_MIN_YEAR ||
        now.year() > AppConfig::RTC_MAX_YEAR) {

        timeValid = false;

        return false;
    }

    dateTime = now;

    return true;
}

// ===============================
// Formatted Date and Time
// ===============================

String RTCManager::getFormattedDateTime() {

    DateTime now;

    if (!getDateTime(now)) {

        return "";
    }

    char buffer[20];

    snprintf(
        buffer,
        sizeof(buffer),
        "%04d-%02d-%02dT%02d:%02d:%02d",
        now.year(),
        now.month(),
        now.day(),
        now.hour(),
        now.minute(),
        now.second()
    );

    return String(buffer);
}

// ===============================
// Parse ISO Date and Time
// ===============================

bool RTCManager::parseDateTime(
    const String& value,
    DateTime& result
) {

    // Expected: YYYY-MM-DDTHH:mm:ss

    if (value.length() != 19) {

        return false;
    }

    if (value[4] != '-' ||
        value[7] != '-' ||
        value[10] != 'T' ||
        value[13] != ':' ||
        value[16] != ':') {

        return false;
    }

    for (int i = 0; i < 19; i++) {

        if (i == 4 || i == 7 ||
            i == 10 || i == 13 || i == 16) {

            continue;
        }

        if (!isDigit(value[i])) {

            return false;
        }
    }

    int year = value.substring(0, 4).toInt();
    int month = value.substring(5, 7).toInt();
    int day = value.substring(8, 10).toInt();

    int hour = value.substring(11, 13).toInt();
    int minute = value.substring(14, 16).toInt();
    int second = value.substring(17, 19).toInt();

    if (year < AppConfig::RTC_MIN_YEAR ||
        year > AppConfig::RTC_MAX_YEAR ||
        month < 1 || month > 12 ||
        day < 1 || day > 31 ||
        hour < 0 || hour > 23 ||
        minute < 0 || minute > 59 ||
        second < 0 || second > 59) {

        return false;
    }

    DateTime candidate(
        year,
        month,
        day,
        hour,
        minute,
        second
    );

    if (!candidate.isValid()) {

        return false;
    }

    result = candidate;

    return true;
}

// ===============================
// Synchronize RTC Time
// ===============================

bool RTCManager::setDateTime(
    const String& dateTime,
    String& error
) {

    error = "";

    DateTime newTime;

    if (!parseDateTime(dateTime, newTime)) {

        error = "Invalid dateTime. Expected YYYY-MM-DDTHH:mm:ss";
        return false;
    }

    refreshStatus();

    if (!available) {

        error = "RTC is unavailable";
        return false;
    }

    rtc.adjust(newTime);

    refreshStatus();

    DateTime actualTime;

    if (!getDateTime(actualTime)) {

        error = "RTC synchronization failed";
        return false;
    }

    uint32_t expected = newTime.unixtime();
    uint32_t actual = actualTime.unixtime();

    if (actual < expected ||
        actual - expected > 2) {

        timeValid = false;

        error = "RTC read-back verification failed";
        return false;
    }

    Serial.print("[RTCManager] Time synchronized: ");
    Serial.println(getFormattedDateTime());

    return true;
}

bool RTCManager::getTemperature(float& temperature) {

    if (!available || !checkConnection()) {

        return false;
    }

    temperature = rtc.getTemperature();

    if (!isfinite(temperature) ||
        temperature < -40.0 ||
        temperature > 85.0) {

        return false;
    }

    return checkConnection();
}
