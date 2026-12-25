package com.irrigation.platform.device;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class DeviceBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DeviceBootstrapRunner.class);

    private final DeviceRepository deviceRepository;
    private final DeviceService deviceService;
    private final boolean enabled;
    private final String defaultDeviceId;
    private final String defaultDeviceToken;

    public DeviceBootstrapRunner(
            DeviceRepository deviceRepository,
            DeviceService deviceService,
            @Value("${irrigation.bootstrap.enabled:true}") boolean enabled,
            @Value("${irrigation.bootstrap.device-id:ESP-Prototype-01}") String defaultDeviceId,
            @Value("${irrigation.bootstrap.device-token:dev-esp-prototype-01-token}") String defaultDeviceToken
    ) {
        this.deviceRepository = deviceRepository;
        this.deviceService = deviceService;
        this.enabled = enabled;
        this.defaultDeviceId = defaultDeviceId;
        this.defaultDeviceToken = defaultDeviceToken;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled || deviceRepository.count() > 0) {
            return;
        }
        deviceService.ensureSeededDevice(
                defaultDeviceId,
                "Hometown Prototype Controller",
                "Overhead Tank Gravity Line (25 Plants)",
                defaultDeviceToken
        );
        log.info("Bootstrapped default device '{}' for local development", defaultDeviceId);
    }
}
