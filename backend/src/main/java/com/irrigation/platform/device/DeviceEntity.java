package com.irrigation.platform.device;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "devices")
public class DeviceEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "device_id", nullable = false, unique = true, length = 64)
    private String deviceId;

    @Column(name = "display_name", nullable = false, length = 120)
    private String displayName;

    @Column(name = "location", length = 160)
    private String location;

    @Column(name = "timezone", nullable = false, length = 64)
    private String timezone = "Asia/Kolkata";

    @Column(name = "token_hash", nullable = false, length = 64)
    private String tokenHash;

    @Column(name = "firmware_version", length = 32)
    private String firmwareVersion;

    @Column(name = "hardware_version", length = 32)
    private String hardwareVersion;

    @Column(name = "applied_config_version", nullable = false)
    private int appliedConfigVersion = 0;

    @Column(name = "desired_config_version", nullable = false)
    private int desiredConfigVersion = 0;

    @Column(name = "desired_enabled", nullable = false)
    private boolean desiredEnabled = false;

    @Column(name = "planned_schedules_json", columnDefinition = "TEXT")
    private String plannedSchedulesJson;

    @Column(name = "run_log_storage_healthy")
    private Boolean runLogStorageHealthy;

    @Column(name = "run_log_dropped")
    private Long runLogDropped;

    @Column(name = "applied_enabled", nullable = false)
    private boolean appliedEnabled = false;

    @Column(name = "heartbeat_interval_seconds", nullable = false)
    private int heartbeatIntervalSeconds = 60;

    @Column(name = "last_seen_at")
    private Instant lastSeenAt;

    @Column(name = "uptime_seconds")
    private Long uptimeSeconds;

    @Column(name = "last_ip", length = 45)
    private String lastIp;

    @Column(name = "lan_ip_override", length = 15)
    private String lanIpOverride;

    @Column(name = "wifi_ssid", length = 64)
    private String wifiSsid;

    @Column(name = "signal_strength")
    private Integer signalStrength;

    @Column(name = "rtc_available", nullable = false)
    private boolean rtcAvailable = false;

    @Column(name = "rtc_time_valid", nullable = false)
    private boolean rtcTimeValid = false;

    @Column(name = "rtc_date_time", length = 32)
    private String rtcDateTime;

    @Column(name = "valve_commanded_open", nullable = false)
    private boolean valveCommandedOpen = false;

    @Column(name = "watering_mode", nullable = false, length = 16)
    private String wateringMode = "NONE";

    @Column(name = "active_schedule_id")
    private Integer activeScheduleId;

    @Column(name = "watering_duration_seconds", nullable = false)
    private int wateringDurationSeconds = 0;

    @Column(name = "watering_elapsed_seconds", nullable = false)
    private int wateringElapsedSeconds = 0;

    @Column(name = "watering_remaining_seconds", nullable = false)
    private int wateringRemainingSeconds = 0;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }
    public String getTokenHash() { return tokenHash; }
    public void setTokenHash(String tokenHash) { this.tokenHash = tokenHash; }
    public String getFirmwareVersion() { return firmwareVersion; }
    public void setFirmwareVersion(String firmwareVersion) { this.firmwareVersion = firmwareVersion; }
    public String getHardwareVersion() { return hardwareVersion; }
    public void setHardwareVersion(String hardwareVersion) { this.hardwareVersion = hardwareVersion; }
    public int getAppliedConfigVersion() { return appliedConfigVersion; }
    public void setAppliedConfigVersion(int appliedConfigVersion) { this.appliedConfigVersion = appliedConfigVersion; }
    public int getDesiredConfigVersion() { return desiredConfigVersion; }
    public void setDesiredConfigVersion(int desiredConfigVersion) { this.desiredConfigVersion = desiredConfigVersion; }
    public boolean isDesiredEnabled() { return desiredEnabled; }
    public void setDesiredEnabled(boolean desiredEnabled) { this.desiredEnabled = desiredEnabled; }
    public String getPlannedSchedulesJson() { return plannedSchedulesJson; }
    public void setPlannedSchedulesJson(String plannedSchedulesJson) { this.plannedSchedulesJson = plannedSchedulesJson; }
    public Boolean getRunLogStorageHealthy() { return runLogStorageHealthy; }
    public void setRunLogStorageHealthy(Boolean runLogStorageHealthy) { this.runLogStorageHealthy = runLogStorageHealthy; }
    public Long getRunLogDropped() { return runLogDropped; }
    public void setRunLogDropped(Long runLogDropped) { this.runLogDropped = runLogDropped; }
    public boolean isAppliedEnabled() { return appliedEnabled; }
    public void setAppliedEnabled(boolean appliedEnabled) { this.appliedEnabled = appliedEnabled; }
    public int getHeartbeatIntervalSeconds() { return heartbeatIntervalSeconds; }
    public void setHeartbeatIntervalSeconds(int heartbeatIntervalSeconds) { this.heartbeatIntervalSeconds = heartbeatIntervalSeconds; }
    public Instant getLastSeenAt() { return lastSeenAt; }
    public void setLastSeenAt(Instant lastSeenAt) { this.lastSeenAt = lastSeenAt; }
    public Long getUptimeSeconds() { return uptimeSeconds; }
    public void setUptimeSeconds(Long uptimeSeconds) { this.uptimeSeconds = uptimeSeconds; }
    public String getLastIp() { return lastIp; }
    public void setLastIp(String lastIp) { this.lastIp = lastIp; }
    public String getLanIpOverride() { return lanIpOverride; }
    public void setLanIpOverride(String lanIpOverride) { this.lanIpOverride = lanIpOverride; }
    public String getWifiSsid() { return wifiSsid; }
    public void setWifiSsid(String wifiSsid) { this.wifiSsid = wifiSsid; }
    public Integer getSignalStrength() { return signalStrength; }
    public void setSignalStrength(Integer signalStrength) { this.signalStrength = signalStrength; }
    public boolean isRtcAvailable() { return rtcAvailable; }
    public void setRtcAvailable(boolean rtcAvailable) { this.rtcAvailable = rtcAvailable; }
    public boolean isRtcTimeValid() { return rtcTimeValid; }
    public void setRtcTimeValid(boolean rtcTimeValid) { this.rtcTimeValid = rtcTimeValid; }
    public String getRtcDateTime() { return rtcDateTime; }
    public void setRtcDateTime(String rtcDateTime) { this.rtcDateTime = rtcDateTime; }
    public boolean isValveCommandedOpen() { return valveCommandedOpen; }
    public void setValveCommandedOpen(boolean valveCommandedOpen) { this.valveCommandedOpen = valveCommandedOpen; }
    public String getWateringMode() { return wateringMode; }
    public void setWateringMode(String wateringMode) { this.wateringMode = wateringMode; }
    public Integer getActiveScheduleId() { return activeScheduleId; }
    public void setActiveScheduleId(Integer activeScheduleId) { this.activeScheduleId = activeScheduleId; }
    public int getWateringDurationSeconds() { return wateringDurationSeconds; }
    public void setWateringDurationSeconds(int wateringDurationSeconds) { this.wateringDurationSeconds = wateringDurationSeconds; }
    public int getWateringElapsedSeconds() { return wateringElapsedSeconds; }
    public void setWateringElapsedSeconds(int wateringElapsedSeconds) { this.wateringElapsedSeconds = wateringElapsedSeconds; }
    public int getWateringRemainingSeconds() { return wateringRemainingSeconds; }
    public void setWateringRemainingSeconds(int wateringRemainingSeconds) { this.wateringRemainingSeconds = wateringRemainingSeconds; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
