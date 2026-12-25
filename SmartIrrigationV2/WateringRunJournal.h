#ifndef WATERING_RUN_JOURNAL_H
#define WATERING_RUN_JOURNAL_H

#include <ArduinoJson.h>
#include <Preferences.h>

#include "ConfigManager.h"
#include "RTCManager.h"

enum class WateringRunEnd : uint8_t {
    EMPTY,
    ACTIVE,
    TIMER,
    STOP_REQUESTED,
    CONFIG_DISABLED,
    CLOCK_INVALID,
    RESTART
};

class WateringRunJournal {
public:
    WateringRunJournal(RTCManager& rtc, const ConfigManager& config);
    void begin();
    void recordStart(uint32_t plannedSeconds, int scheduleId);
    void recordStop(uint32_t elapsedMillis, WateringRunEnd reason);
    void checkpoint(uint32_t elapsedMillis);
    void retryStorage();
    void appendReport(JsonObject report) const;
    bool acknowledge(JsonArrayConst ids);
    bool hasPendingRuns() const;

private:
    static constexpr int CAPACITY = 64;
    static constexpr int BATCH_SIZE = 8;
    static constexpr uint32_t CHECKPOINT_INTERVAL_MS = 60'000;

    struct Record {
        uint8_t runId[16] = {};
        uint32_t sequence = 0;
        uint32_t plannedSeconds = 0;
        uint32_t elapsedMillis = 0;
        int32_t scheduleId = 0;
        int32_t configVersion = 0;
        char openedAt[20] = {};
        char closedAt[20] = {};
        WateringRunEnd end = WateringRunEnd::EMPTY;
    };

    RTCManager& rtc;
    const ConfigManager& config;
    Preferences storage;
    Record records[CAPACITY] = {};
    bool dirty[CAPACITY] = {};
    bool storageOpen = false;
    bool unreadableRecord = false;
    uint32_t sequence = 0;
    uint32_t droppedRuns = 0;
    bool droppedCountDirty = false;
    uint32_t lastRetry = 0;
    int activeSlot = -1;

    void persist(int slot);
    void persistDroppedCount();
    static void formatKey(int slot, char (&key)[8]);
    static void formatId(const Record& record, char (&id)[33]);
    static const char* reasonName(WateringRunEnd reason);
    static bool isComplete(const Record& record);
};

#endif
