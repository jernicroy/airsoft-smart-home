package com.irrigation.platform.config;

import com.irrigation.platform.device.DeviceEntity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface DeviceConfigRepository extends JpaRepository<DeviceConfigEntity, Long> {

    @EntityGraph(attributePaths = "schedules")
    Optional<DeviceConfigEntity> findTopByDeviceOrderByConfigVersionDesc(DeviceEntity device);

    Optional<DeviceConfigEntity> findByDeviceAndConfigVersion(DeviceEntity device, int configVersion);
}
