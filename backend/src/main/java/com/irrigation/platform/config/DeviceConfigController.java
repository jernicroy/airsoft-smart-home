package com.irrigation.platform.config;

import com.irrigation.platform.config.ConfigDtos.DeviceConfigResponse;
import com.irrigation.platform.config.ConfigDtos.UpdateDeviceConfigRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/devices/{deviceId}/config")
public class DeviceConfigController {

    private final DeviceConfigService configService;

    public DeviceConfigController(DeviceConfigService configService) {
        this.configService = configService;
    }

    @GetMapping
    public DeviceConfigResponse getConfig(@PathVariable String deviceId) {
        return configService.getLatestConfig(deviceId);
    }

    @PutMapping
    public DeviceConfigResponse updateConfig(
            @PathVariable String deviceId,
            @Valid @RequestBody UpdateDeviceConfigRequest request
    ) {
        return configService.saveDesiredConfig(deviceId, request);
    }
}
