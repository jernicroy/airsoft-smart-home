package com.irrigation.platform.config;

import com.irrigation.platform.device.DeviceEntity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "device_configs")
public class DeviceConfigEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "device_fk", nullable = false)
    private DeviceEntity device;

    @Column(name = "config_version", nullable = false)
    private int configVersion;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Column(name = "max_watering_duration_seconds", nullable = false)
    private int maxWateringDurationSeconds;

    @Column(name = "heartbeat_interval_seconds", nullable = false)
    private int heartbeatIntervalSeconds;

    @Column(name = "raw_esp_json", nullable = false, columnDefinition = "TEXT")
    private String rawEspJson;

    @Enumerated(EnumType.STRING)
    @Column(name = "sync_status", nullable = false, length = 24)
    private ConfigSyncStatus syncStatus = ConfigSyncStatus.PENDING;

    @Column(name = "sync_error", length = 255)
    private String syncError;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "applied_at")
    private Instant appliedAt;

    @OneToMany(mappedBy = "deviceConfig", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("scheduleId ASC")
    private List<WateringScheduleEntity> schedules = new ArrayList<>();

    @PrePersist
    void onCreate() {
        this.createdAt = Instant.now();
    }

    public void addSchedule(WateringScheduleEntity schedule) {
        schedule.setDeviceConfig(this);
        this.schedules.add(schedule);
    }

    public Long getId() { return id; }
    public DeviceEntity getDevice() { return device; }
    public void setDevice(DeviceEntity device) { this.device = device; }
    public int getConfigVersion() { return configVersion; }
    public void setConfigVersion(int configVersion) { this.configVersion = configVersion; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public int getMaxWateringDurationSeconds() { return maxWateringDurationSeconds; }
    public void setMaxWateringDurationSeconds(int maxWateringDurationSeconds) { this.maxWateringDurationSeconds = maxWateringDurationSeconds; }
    public int getHeartbeatIntervalSeconds() { return heartbeatIntervalSeconds; }
    public void setHeartbeatIntervalSeconds(int heartbeatIntervalSeconds) { this.heartbeatIntervalSeconds = heartbeatIntervalSeconds; }
    public String getRawEspJson() { return rawEspJson; }
    public void setRawEspJson(String rawEspJson) { this.rawEspJson = rawEspJson; }
    public ConfigSyncStatus getSyncStatus() { return syncStatus; }
    public void setSyncStatus(ConfigSyncStatus syncStatus) { this.syncStatus = syncStatus; }
    public String getSyncError() { return syncError; }
    public void setSyncError(String syncError) { this.syncError = syncError; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getAppliedAt() { return appliedAt; }
    public void setAppliedAt(Instant appliedAt) { this.appliedAt = appliedAt; }
    public List<WateringScheduleEntity> getSchedules() { return schedules; }
}
