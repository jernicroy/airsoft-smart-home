package com.irrigation.platform.integration;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.irrigation.platform.device.DeviceDtos.LanTestResponse;
import com.irrigation.platform.device.DeviceDtos.LanTestStatus;
import com.irrigation.platform.device.DeviceEntity;
import com.irrigation.platform.device.DeviceLanAddress;
import com.irrigation.platform.device.DeviceService;
import com.irrigation.platform.integration.IntegrationDtos.RtcSnapshot;
import com.irrigation.platform.integration.IntegrationDtos.WateringSnapshot;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
public class DeviceLanClient {

    private static final Duration TIMEOUT = Duration.ofMillis(1500);
    private static final Reply NOT_SENT = new Reply(0, MissingNode.getInstance(), false);
    private static final Reply UNCONFIRMED = new Reply(0, MissingNode.getInstance(), true);

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .proxy(ProxySelector.of(null))
            .version(HttpClient.Version.HTTP_1_1)
            .build();
    private final DeviceService deviceService;
    private final ObjectMapper objectMapper;
    private final boolean enabled;

    public DeviceLanClient(
            DeviceService deviceService,
            ObjectMapper objectMapper,
            @Value("${irrigation.device.lan-push-enabled:true}") boolean enabled
    ) {
        this.deviceService = deviceService;
        this.objectMapper = objectMapper;
        this.enabled = enabled;
    }

    public Optional<Connection> connect(DeviceEntity device) {
        String ip = DeviceLanAddress.targetIp(device.getLanIpOverride(), device.getLastIp());
        if (!enabled || ip == null) return Optional.empty();
        Connection connection = new Connection(ip, System.nanoTime() + TIMEOUT.toNanos());
        Reply probe = connection.send("GET", "/api/status", null);
        if (checkStatus(device, probe) != LanTestStatus.CONNECTED) {
            return Optional.empty();
        }

        JsonNode status = probe.body();
        try {
            RtcSnapshot rtc = objectMapper.treeToValue(status.get("rtc"), RtcSnapshot.class);
            WateringSnapshot watering = objectMapper.treeToValue(status.get("watering"), WateringSnapshot.class);
            deviceService.applySnapshots(device, rtc, watering);
            device.setAppliedConfigVersion(status.get("configVersion").asInt());
            device.setAppliedEnabled(status.get("enabled").asBoolean());
            device.setLastSeenAt(Instant.now());
            return Optional.of(connection);
        } catch (JsonProcessingException ex) {
            return Optional.empty();
        }
    }

    public LanTestResponse testConnection(DeviceEntity device, String fixedIp) {
        String ip = DeviceLanAddress.targetIp(fixedIp, device.getLastIp());
        if (!enabled) return new LanTestResponse(ip, LanTestStatus.DISABLED);
        if (ip == null) return new LanTestResponse(null, LanTestStatus.NO_ADDRESS);
        Connection connection = new Connection(ip, System.nanoTime() + TIMEOUT.toNanos());
        return new LanTestResponse(ip, checkStatus(device, connection.send("GET", "/api/status", null)));
    }

    private static LanTestStatus checkStatus(DeviceEntity device, Reply probe) {
        if (probe.statusCode() == 0) return LanTestStatus.UNREACHABLE;
        JsonNode status = probe.body();
        if (probe.statusCode() != 200 || !status.path("deviceId").isTextual()) return LanTestStatus.INVALID_RESPONSE;
        if (!device.getDeviceId().equals(status.get("deviceId").asText())) return LanTestStatus.WRONG_DEVICE;
        if (!status.path("configVersion").canConvertToInt() || !status.path("enabled").isBoolean()
                || !status.path("watering").path("valveCommandedOpen").isBoolean() || !status.path("rtc").isObject()) {
            return LanTestStatus.INVALID_RESPONSE;
        }
        return LanTestStatus.CONNECTED;
    }

    public record Reply(int statusCode, JsonNode body, boolean mayHaveExecuted) {
        public boolean successful() {
            return statusCode == 200 && "SUCCESS".equals(body.path("status").asText());
        }

        public boolean rejected() {
            return statusCode == 400 || statusCode == 409 || statusCode == 413 || statusCode == 503;
        }

        public String message() {
            return body.path("message").asText("ESP32 returned HTTP " + statusCode);
        }
    }

    public final class Connection {
        private final String ip;
        private final long deadline;

        private Connection(String ip, long deadline) {
            this.ip = ip;
            this.deadline = deadline;
        }

        public Reply send(String method, String path, String json) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                return NOT_SENT;
            }

            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://" + ip + path))
                    .timeout(Duration.ofNanos(remaining));
            if (json == null) {
                request.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                request.header("Content-Type", "application/json")
                        .method(method, HttpRequest.BodyPublishers.ofString(json));
            }

            var responseFuture = client.sendAsync(request.build(), HttpResponse.BodyHandlers.ofString());
            try {
                HttpResponse<String> response = responseFuture.get(remaining, TimeUnit.NANOSECONDS);
                JsonNode body;
                try {
                    body = objectMapper.readTree(response.body());
                } catch (JsonProcessingException ex) {
                    body = MissingNode.getInstance();
                }
                return new Reply(response.statusCode(), body == null ? MissingNode.getInstance() : body, true);
            } catch (ExecutionException ex) {
                Throwable cause = ex.getCause();
                if (cause instanceof ConnectException || cause instanceof HttpConnectTimeoutException
                        || cause instanceof NoRouteToHostException) {
                    return NOT_SENT;
                }
                return UNCONFIRMED;
            } catch (TimeoutException ex) {
                responseFuture.cancel(true);
                return UNCONFIRMED;
            } catch (InterruptedException ex) {
                responseFuture.cancel(true);
                Thread.currentThread().interrupt();
                return UNCONFIRMED;
            }
        }
    }
}
