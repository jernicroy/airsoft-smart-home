#include "WateringRunJournal.h"
#include "AppConfig.h"
#include <esp_random.h>

WateringRunJournal::WateringRunJournal(RTCManager& rtc, const ConfigManager& config)
    : rtc(rtc), config(config) {}

void WateringRunJournal::begin() {
    storageOpen = storage.begin("watering_runs", false);
    if (!storageOpen) {
        Serial.println("[RunJournal] Storage unavailable");
        return;
    }

    droppedRuns = storage.getUInt("dropped", 0);
    for (int slot = 0; slot < CAPACITY; ++slot) {
        char key[8];
        formatKey(slot, key);
        Record& record = records[slot];
        if (!storage.isKey(key)) continue;
        if (storage.getBytesLength(key) != sizeof(record)
            || storage.getBytes(key, &record, sizeof(record)) != sizeof(record)
            || record.sequence == 0 || record.plannedSeconds == 0 || record.plannedSeconds > AppConfig::MAX_DURATION
            || record.configVersion < 0 || record.end < WateringRunEnd::ACTIVE || record.end > WateringRunEnd::RESTART) {
            record = Record{};
            if (storage.remove(key)) {
                if (droppedRuns < UINT32_MAX) ++droppedRuns;
                persistDroppedCount();
            } else {
                unreadableRecord = true;
            }
            continue;
        }
        record.openedAt[sizeof(record.openedAt) - 1] = '\0';
        record.closedAt[sizeof(record.closedAt) - 1] = '\0';
        if (record.sequence > sequence) sequence = record.sequence;
        if (record.end == WateringRunEnd::ACTIVE) {
            // An open valve command did not survive reboot. Keep the last elapsed checkpoint.
            record.end = WateringRunEnd::RESTART;
            persist(slot);
        }
    }
}

void WateringRunJournal::recordStart(uint32_t plannedSeconds, int scheduleId) {
    for (int slot = 0; slot < CAPACITY; ++slot) {
        if (records[slot].end != WateringRunEnd::EMPTY) continue;
        Record& record = records[slot];
        record = Record{};
        esp_fill_random(record.runId, sizeof(record.runId));
        record.sequence = ++sequence;
        record.plannedSeconds = plannedSeconds;
        record.scheduleId = scheduleId;
        record.configVersion = config.getTypedConfig().configVersion;
        record.end = WateringRunEnd::ACTIVE;
        rtc.getFormattedDateTime().toCharArray(record.openedAt, sizeof(record.openedAt));
        activeSlot = slot;
        persist(slot);
        return;
    }
    if (droppedRuns < UINT32_MAX) ++droppedRuns;
    persistDroppedCount();
    Serial.println("[RunJournal] Unsynced log is full");
}

void WateringRunJournal::recordStop(uint32_t elapsedMillis, WateringRunEnd reason) {
    if (activeSlot < 0) return;
    Record& record = records[activeSlot];
    record.elapsedMillis = elapsedMillis;
    record.end = reason;
    rtc.getFormattedDateTime().toCharArray(record.closedAt, sizeof(record.closedAt));
    persist(activeSlot);
    activeSlot = -1;
}

void WateringRunJournal::checkpoint(uint32_t elapsedMillis) {
    if (activeSlot < 0) return;
    Record& record = records[activeSlot];
    if (elapsedMillis - record.elapsedMillis >= CHECKPOINT_INTERVAL_MS) {
        record.elapsedMillis = elapsedMillis;
        persist(activeSlot);
    }
}

void WateringRunJournal::retryStorage() {
    if (!storageOpen || millis() - lastRetry < 5000) return;
    lastRetry = millis();
    if (droppedCountDirty) persistDroppedCount();
    for (int slot = 0; slot < CAPACITY; ++slot) {
        if (dirty[slot]) {
            persist(slot);
            break;
        }
    }
}

void WateringRunJournal::appendReport(JsonObject report) const {
    bool healthy = storageOpen && !unreadableRecord && !droppedCountDirty;
    for (bool waiting : dirty) healthy = healthy && !waiting;
    report["storageHealthy"] = healthy;
    report["droppedRuns"] = droppedRuns;
    report["timezone"] = AppConfig::TIMEZONE;
    JsonArray runs = report["runs"].to<JsonArray>();
    uint32_t previous = 0;
    for (int batch = 0; batch < BATCH_SIZE; ++batch) {
        const Record* next = nullptr;
        for (const Record& record : records) {
            if (isComplete(record) && record.sequence > previous
                && (!next || record.sequence < next->sequence)) {
                next = &record;
            }
        }
        if (!next) break;
        const Record& record = *next;
        previous = record.sequence;
        char id[33];
        formatId(record, id);
        JsonObject run = runs.add<JsonObject>();
        run["runId"] = String(id);
        run["mode"] = record.scheduleId > 0 ? "SCHEDULED" : "MANUAL";
        if (record.scheduleId > 0) run["scheduleId"] = record.scheduleId;
        run["configVersion"] = record.configVersion;
        if (record.openedAt[0]) run["openedAt"] = String(record.openedAt);
        if (record.closedAt[0]) run["closedAt"] = String(record.closedAt);
        run["plannedSeconds"] = record.plannedSeconds;
        if (record.end != WateringRunEnd::RESTART || record.elapsedMillis > 0) {
            run["elapsedMillis"] = record.elapsedMillis;
        }
        run["endReason"] = reasonName(record.end);
    }
}

bool WateringRunJournal::acknowledge(JsonArrayConst ids) {
    bool removed = false;
    for (JsonVariantConst value : ids) {
        const char* acknowledged = value.as<const char*>();
        if (!acknowledged) continue;
        for (int slot = 0; slot < CAPACITY; ++slot) {
            Record& record = records[slot];
            if (!isComplete(record)) continue;
            char id[33];
            formatId(record, id);
            if (strcmp(id, acknowledged) != 0) continue;
            char key[8];
            formatKey(slot, key);
            if (storageOpen && storage.isKey(key) && !storage.remove(key)) break;
            record = Record{};
            dirty[slot] = false;
            removed = true;
            break;
        }
    }
    return removed;
}

bool WateringRunJournal::hasPendingRuns() const {
    for (const Record& record : records) {
        if (isComplete(record)) return true;
    }
    return false;
}

void WateringRunJournal::persist(int slot) {
    char key[8];
    formatKey(slot, key);
    dirty[slot] = !storageOpen || storage.putBytes(key, &records[slot], sizeof(Record)) != sizeof(Record);
}

void WateringRunJournal::persistDroppedCount() {
    droppedCountDirty = !storageOpen || storage.putUInt("dropped", droppedRuns) != sizeof(droppedRuns);
}

void WateringRunJournal::formatKey(int slot, char (&key)[8]) {
    snprintf(key, sizeof(key), "run%02d", slot);
}

void WateringRunJournal::formatId(const Record& record, char (&id)[33]) {
    static const char hex[] = "0123456789abcdef";
    for (size_t index = 0; index < sizeof(record.runId); ++index) {
        id[2 * index] = hex[record.runId[index] >> 4];
        id[2 * index + 1] = hex[record.runId[index] & 15];
    }
    id[32] = '\0';
}

const char* WateringRunJournal::reasonName(WateringRunEnd reason) {
    switch (reason) {
        case WateringRunEnd::TIMER: return "TIMER";
        case WateringRunEnd::STOP_REQUESTED: return "STOP_REQUESTED";
        case WateringRunEnd::CONFIG_DISABLED: return "DISABLED";
        case WateringRunEnd::CLOCK_INVALID: return "CLOCK_INVALID";
        default: return "RESTART";
    }
}

bool WateringRunJournal::isComplete(const Record& record) {
    return record.end >= WateringRunEnd::TIMER;
}
