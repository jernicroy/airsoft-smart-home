
#include "WiFiManagerService.h"
#include "AppConfig.h"

void WiFiManagerService::begin() {

    Serial.println("[WiFiManagerService] Initializing");

    WiFi.mode(WIFI_STA);
    WiFi.setAutoReconnect(false);

    connect();
}

void WiFiManagerService::connect() {

    lastConnectionAttempt = millis();

    Serial.print("[WiFiManagerService] Connecting to: ");
    Serial.println(AppConfig::WIFI_SSID);

    WiFi.begin(
        AppConfig::WIFI_SSID,
        AppConfig::WIFI_PASSWORD
    );
}

void WiFiManagerService::update() {

    bool connected = isConnected();

    if (connected) {

        if (!previouslyConnected) {

            Serial.println(
                "[WiFiManagerService] WiFi connected"
            );

            printNetworkInfo();
        }

    } else {

        if (previouslyConnected) {

            Serial.println(
                "[WiFiManagerService] WiFi disconnected"
            );
        }

        if (millis() - lastConnectionAttempt >=
            AppConfig::WIFI_RETRY_INTERVAL) {

            connect();
        }
    }

    previouslyConnected = connected;
}

bool WiFiManagerService::isConnected() const {

    return WiFi.status() == WL_CONNECTED;
}

String WiFiManagerService::getIPAddress() const {

    return WiFi.localIP().toString();
}

String WiFiManagerService::getMacAddress() const {

    return WiFi.macAddress();
}

String WiFiManagerService::getSSID() const {

    return WiFi.SSID();
}

int32_t WiFiManagerService::getSignalStrength() const {

    return WiFi.RSSI();
}

void WiFiManagerService::printNetworkInfo() const {

    Serial.println("==============================");

    Serial.print("SSID: ");
    Serial.println(getSSID());

    Serial.print("IP Address: ");
    Serial.println(getIPAddress());

    Serial.print("MAC Address: ");
    Serial.println(getMacAddress());

    Serial.print("Signal Strength: ");
    Serial.print(getSignalStrength());
    Serial.println(" dBm");

    Serial.println("==============================");
}
