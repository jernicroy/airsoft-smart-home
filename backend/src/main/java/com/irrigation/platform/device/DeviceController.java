package com.irrigation.platform.device;

import com.irrigation.platform.device.DeviceDtos.DeviceSummary;
import com.irrigation.platform.device.DeviceDtos.RegisterDeviceRequest;
import com.irrigation.platform.device.DeviceDtos.RegisterDeviceResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/devices")
public class DeviceController {

    private final DeviceService deviceService;

    public DeviceController(DeviceService deviceService) {
        this.deviceService = deviceService;
    }

    @GetMapping
    public List<DeviceSummary> listDevices() {
        return deviceService.listDevices();
    }

    @GetMapping("/{deviceId}")
    public DeviceSummary getDevice(@PathVariable String deviceId) {
        return deviceService.getDeviceSummary(deviceId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RegisterDeviceResponse registerDevice(@Valid @RequestBody RegisterDeviceRequest request) {
        return deviceService.registerDevice(request);
    }
}
