package com.irrigation.platform.device;

import com.irrigation.platform.device.DeviceDtos.DeviceSummary;
import com.irrigation.platform.device.DeviceDtos.RegisterDeviceRequest;
import com.irrigation.platform.device.DeviceDtos.RegisterDeviceResponse;
import com.irrigation.platform.device.DeviceDtos.LanTestResponse;
import com.irrigation.platform.device.DeviceDtos.UpdateDeviceConnectionRequest;
import com.irrigation.platform.device.DeviceDtos.UpdateDeviceDetailsRequest;
import com.irrigation.platform.integration.DeviceLanClient;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/devices")
public class DeviceController {

    private final DeviceService deviceService;
    private final DeviceLanClient lanClient;

    public DeviceController(DeviceService deviceService, DeviceLanClient lanClient) {
        this.deviceService = deviceService;
        this.lanClient = lanClient;
    }

    @GetMapping
    public List<DeviceSummary> listDevices() {
        return deviceService.listDevices();
    }

    @GetMapping("/{deviceId}")
    public DeviceSummary getDevice(@PathVariable String deviceId) {
        return deviceService.getDeviceSummary(deviceId);
    }

    @PutMapping("/{deviceId}/details")
    public DeviceSummary updateDetails(@PathVariable String deviceId, @Valid @RequestBody UpdateDeviceDetailsRequest request) {
        return deviceService.updateDetails(deviceId, request);
    }

    @PutMapping("/{deviceId}/connection")
    public DeviceSummary updateConnection(@PathVariable String deviceId, @Valid @RequestBody UpdateDeviceConnectionRequest request) {
        return deviceService.updateConnection(deviceId, request.fixedIp());
    }

    @PostMapping("/{deviceId}/connection/test")
    public LanTestResponse testConnection(@PathVariable String deviceId, @Valid @RequestBody UpdateDeviceConnectionRequest request) {
        return lanClient.testConnection(deviceService.requireByDeviceId(deviceId), DeviceLanAddress.fixedIp(request.fixedIp()));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RegisterDeviceResponse registerDevice(@Valid @RequestBody RegisterDeviceRequest request) {
        return deviceService.registerDevice(request);
    }
}
