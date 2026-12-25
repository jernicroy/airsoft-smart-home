
#ifndef IRRIGATION_RTC_MANAGER_H
#define IRRIGATION_RTC_MANAGER_H

#include <Arduino.h>
#include <Wire.h>
#include <RTClib.h>

class RTCManager {

public:

    void begin();
    void update();

    bool isAvailable() const;
    bool isTimeValid() const;
    bool getTemperature(float& temperature);

    bool getDateTime(DateTime& dateTime);

    String getFormattedDateTime();

    bool setDateTime(
        const String& dateTime,
        String& error
    );

private:

    RTC_DS3231 rtc;

    bool available = false;
    bool timeValid = false;

    unsigned long lastCheck = 0;

    bool checkConnection();

    void refreshStatus();

    bool parseDateTime(
        const String& value,
        DateTime& result
    );

};

#endif
