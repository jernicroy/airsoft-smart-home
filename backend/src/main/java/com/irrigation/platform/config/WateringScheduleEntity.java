package com.irrigation.platform.config;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "watering_schedules")
public class WateringScheduleEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "device_config_fk", nullable = false)
    private DeviceConfigEntity deviceConfig;

    @Column(name = "schedule_id", nullable = false)
    private int scheduleId;

    @Column(name = "start_time", nullable = false, length = 5)
    private String startTime;

    @Column(name = "duration_seconds", nullable = false)
    private int durationSeconds;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    public Long getId() { return id; }
    public DeviceConfigEntity getDeviceConfig() { return deviceConfig; }
    public void setDeviceConfig(DeviceConfigEntity deviceConfig) { this.deviceConfig = deviceConfig; }
    public int getScheduleId() { return scheduleId; }
    public void setScheduleId(int scheduleId) { this.scheduleId = scheduleId; }
    public String getStartTime() { return startTime; }
    public void setStartTime(String startTime) { this.startTime = startTime; }
    public int getDurationSeconds() { return durationSeconds; }
    public void setDurationSeconds(int durationSeconds) { this.durationSeconds = durationSeconds; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
}
