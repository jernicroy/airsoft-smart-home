package com.irrigation.platform.integration;

import com.irrigation.platform.integration.IntegrationDtos.CommandAckRequest;
import com.irrigation.platform.integration.IntegrationDtos.HeartbeatRequest;
import com.irrigation.platform.integration.IntegrationDtos.HeartbeatResponse;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/device")
public class DeviceGatewayController {

    private final DeviceGatewayService gatewayService;

    public DeviceGatewayController(DeviceGatewayService gatewayService) {
        this.gatewayService = gatewayService;
    }

    @PostMapping("/heartbeat")
    public HeartbeatResponse heartbeat(
            Authentication authentication,
            @Valid @RequestBody HeartbeatRequest request
    ) {
        return gatewayService.handleHeartbeat(authentication.getName(), request);
    }

    @PostMapping("/commands/{commandId}/ack")
    public Map<String, Object> ackCommand(
            Authentication authentication,
            @PathVariable UUID commandId,
            @Valid @RequestBody CommandAckRequest ack
    ) {
        gatewayService.handleCommandAck(authentication.getName(), commandId, ack);
        return Map.of("status", "SUCCESS");
    }
}
