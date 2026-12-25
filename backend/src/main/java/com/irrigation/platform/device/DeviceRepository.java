package com.irrigation.platform.device;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DeviceRepository extends JpaRepository<DeviceEntity, Long> {

    Optional<DeviceEntity> findByDeviceId(String deviceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM DeviceEntity d WHERE d.deviceId = :deviceId")
    Optional<DeviceEntity> findByDeviceIdForUpdate(@Param("deviceId") String deviceId);

    Optional<DeviceEntity> findByTokenHash(String tokenHash);

    boolean existsByDeviceId(String deviceId);

    List<DeviceEntity> findAllByOrderByDeviceIdAsc();
}
