package com.irrigation.platform.command;

import com.irrigation.platform.device.DeviceEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DeviceCommandRepository extends JpaRepository<DeviceCommandEntity, Long> {

    Optional<DeviceCommandEntity> findByCommandId(UUID commandId);

    Optional<DeviceCommandEntity> findByDeviceAndIdempotencyKey(DeviceEntity device, String idempotencyKey);

    List<DeviceCommandEntity> findTop25ByDeviceOrderByCreatedAtDesc(DeviceEntity device);

    @Query("""
            SELECT c FROM DeviceCommandEntity c
            WHERE c.device = :device
              AND c.status IN :statuses
              AND c.expiresAt > :now
            ORDER BY c.createdAt ASC
            """)
    List<DeviceCommandEntity> findActiveForDelivery(
            @Param("device") DeviceEntity device,
            @Param("statuses") List<CommandStatus> statuses,
            @Param("now") Instant now
    );

    @Modifying
    @Query("""
            UPDATE DeviceCommandEntity c
            SET c.status = com.irrigation.platform.command.CommandStatus.EXPIRED,
                c.resultMessage = 'Expired before device acknowledgement'
            WHERE c.status IN :activeStatuses
              AND c.expiresAt <= :now
            """)
    int markExpiredCommands(
            @Param("activeStatuses") List<CommandStatus> activeStatuses,
            @Param("now") Instant now
    );
}
