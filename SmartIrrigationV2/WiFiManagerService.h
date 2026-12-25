
#ifndef WIFI_MANAGER_SERVICE_H
#define WIFI_MANAGER_SERVICE_H

#include <Arduino.h>
#include <WiFi.h>

class WiFiManagerService {

public:
    void begin();
    void update();

    bool isConnected() const;
    String getIPAddress() const;
    String getMacAddress() const;
    String getSSID() const;
    int32_t getSignalStrength() const;

private:
    bool previouslyConnected = false;

    unsigned long lastConnectionAttempt = 0;

    void connect();
    void printNetworkInfo() const;

};

#endif
