package com.irrigation.platform;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.irrigation.platform.command.CommandService;
import com.irrigation.platform.command.CommandStatus;
import com.irrigation.platform.command.DeviceCommandRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EndToEndFlowIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CommandService commandService;

    @Autowired
    private DeviceCommandRepository commandRepository;

    @Test
    void servesDashboardForDirectPageLinksBeforeSignIn() throws Exception {
        mockMvc.perform(get("/devices"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/index.html"));

        for (String page : new String[]{"overview", "water-now", "schedules", "activity"}) {
            mockMvc.perform(get("/devices/ESP-Prototype-01/" + page))
                    .andExpect(status().isOk())
                    .andExpect(forwardedUrl("/index.html"));
        }
    }

    @Test
    void rejectsUnauthenticatedOwnerAndDeviceRequests() throws Exception {
        mockMvc.perform(get("/api/v1/devices"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/device/heartbeat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/device/heartbeat")
                        .header("X-Device-Token", "wrong-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void editsDeviceDetailsAndKeepsTheFixedLanAddressSeparateFromHeartbeats() throws Exception {
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"admin","password":"test-password"}
                                """))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        MvcResult me = mockMvc.perform(get("/api/v1/auth/me").session(session)).andReturn();
        Cookie csrf = me.getResponse().getCookie("XSRF-TOKEN");
        assertThat(csrf).isNotNull();

        String url = "/api/v1/devices/ESP-LAN-02";
        MvcResult registration = mockMvc.perform(post("/api/v1/devices")
                        .session(session).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"deviceId":"ESP-LAN-02","displayName":"Courtyard","timezone":"Asia/Kolkata"}
                                """))
                .andExpect(status().isCreated()).andReturn();
        String token = objectMapper.readTree(registration.getResponse().getContentAsString()).get("rawDeviceToken").asText();

        mockMvc.perform(put(url + "/details")
                        .session(session).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"displayName":"Terrace controller","location":"Terrace"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Terrace controller"))
                .andExpect(jsonPath("$.location").value("Terrace"));

        mockMvc.perform(put(url + "/connection")
                        .session(session).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"fixedIp\":\"127.0.0.1\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put(url + "/connection")
                        .session(session).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"fixedIp\":\"192.168.31.130\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lanIpOverride").value("192.168.31.130"))
                .andExpect(jsonPath("$.lanTargetIp").value("192.168.31.130"));

        mockMvc.perform(post("/api/device/heartbeat")
                        .header("X-Device-Token", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"deviceId":"ESP-LAN-02","network":{"connected":true,"ipAddress":"192.168.31.131"}}
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(post(url + "/connection/test")
                        .session(session).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"fixedIp\":\"192.168.31.132\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ipAddress").value("192.168.31.132"))
                .andExpect(jsonPath("$.status").value("DISABLED"));
        mockMvc.perform(get(url).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastIp").value("192.168.31.131"))
                .andExpect(jsonPath("$.lanTargetIp").value("192.168.31.130"));

        mockMvc.perform(put(url + "/connection")
                        .session(session).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"fixedIp\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lanIpOverride").doesNotExist())
                .andExpect(jsonPath("$.lanTargetIp").value("192.168.31.131"));
    }

    @Test
    void syncsRecordedRunsWithoutDuplicatesAndPreservesUnknownStopTime() throws Exception {
        String heartbeat = """
                {
                  "deviceId": "ESP-Prototype-01",
                  "configVersion": 1,
                  "wateringRunLog": {
                    "timezone": "Asia/Kolkata", "storageHealthy": true, "droppedRuns": 2,
                    "runs": [
                      {"runId": "11111111111111111111111111111111", "mode": "SCHEDULED", "scheduleId": 7,
                       "configVersion": 1, "openedAt": "2026-12-11T10:00:00", "closedAt": "2026-12-11T10:01:01",
                       "plannedSeconds": 60, "elapsedMillis": 61017, "endReason": "TIMER"},
                      {"runId": "22222222222222222222222222222222", "mode": "MANUAL", "configVersion": 1,
                       "openedAt": "2026-12-12T09:00:00", "plannedSeconds": 300,
                       "elapsedMillis": 60012, "endReason": "RESTART"}
                    ]
                  }
                }
                """;
        for (int attempt = 0; attempt < 2; attempt++) {
            mockMvc.perform(post("/api/device/heartbeat")
                            .header("X-Device-Token", "test-device-token")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(heartbeat))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.wateringRunAcks[0]").value("11111111111111111111111111111111"))
                    .andExpect(jsonPath("$.wateringRunAcks[1]").value("22222222222222222222222222222222"));
        }

        String historyUrl = "/api/v1/devices/ESP-Prototype-01/watering-runs";
        mockMvc.perform(get(historyUrl)).andExpect(status().isUnauthorized());
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"admin","password":"test-password"}
                                """))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        mockMvc.perform(get(historyUrl).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runCount").value(2))
                .andExpect(jsonPath("$.recordedMillis").value(61017))
                .andExpect(jsonPath("$.incompleteRuns").value(1))
                .andExpect(jsonPath("$.droppedRuns").value(2))
                .andExpect(jsonPath("$.runs[0].run.endReason").value("RESTART"))
                .andExpect(jsonPath("$.runs[0].run.elapsedMillis").value(60012))
                .andExpect(jsonPath("$.runs[0].run.closedAt").doesNotExist());
        mockMvc.perform(get(historyUrl).param("date", "2026-12-11").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runCount").value(1))
                .andExpect(jsonPath("$.runs[0].run.scheduleId").value(7))
                .andExpect(jsonPath("$.runs[0].run.elapsedMillis").value(61017))
                .andExpect(jsonPath("$.runs[0].timezone").value("Asia/Kolkata"));
    }

    @Test
    void fullEndToEndConfigSyncAndCommandLifecycle() throws Exception {
        // 1. Owner logs in and fetches CSRF token
        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"admin","password":"test-password"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andReturn();

        MockHttpSession session = (MockHttpSession) loginResult.getRequest().getSession(false);
        assertThat(session).isNotNull();

        MvcResult meResult = mockMvc.perform(get("/api/v1/auth/me").session(session))
                .andExpect(status().isOk())
                .andReturn();
        Cookie xsrfCookie = meResult.getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrfCookie).isNotNull();

        // 2. Device sends initial heartbeat (configVersion=1, enabled=false)
        String initialHeartbeat = """
                {
                  "deviceId": "ESP-Prototype-01",
                  "firmwareVersion": "1.0.0",
                  "hardwareVersion": "1.0.0",
                  "uptimeSeconds": 30,
                  "configVersion": 1,
                  "enabled": false,
                  "network": {"connected": true, "ipAddress": "192.168.31.125", "ssid": "AirFiber-BR-5G", "signalStrength": -52},
                  "rtc": {"available": true, "timeValid": true, "timezone": "Asia/Kolkata", "dateTime": "2026-12-11T10:55:00"},
                  "watering": {"active": false, "valveCommandedOpen": false, "mode": "NONE", "scheduleId": null, "durationSeconds": 0, "elapsedSeconds": 0, "remainingSeconds": 0}
                }
                """;

        mockMvc.perform(post("/api/device/heartbeat")
                        .header("X-Device-Token", "test-device-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(initialHeartbeat))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.desiredConfig").doesNotExist())
                .andExpect(jsonPath("$.pendingCommands").isEmpty());

        // 3. Owner updates schedule config -> monotonic configVersion becomes 2
        mockMvc.perform(put("/api/v1/devices/ESP-Prototype-01/config")
                        .session(session)
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "enabled": true,
                                  "maxWateringDurationSeconds": 1800,
                                  "heartbeatIntervalSeconds": 15,
                                  "schedules": [
                                    {"id": 1, "startTime": "07:00:00", "durationSeconds": 600, "enabled": true},
                                    {"id": 2, "startTime": "09:00", "durationSeconds": 60, "enabled": true,
                                     "frequency": "WEEKLY", "daysOfWeek": ["MONDAY", "FRIDAY"]}
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configVersion").value(2))
                .andExpect(jsonPath("$.schedules[0].startTime").value("07:00"))
                .andExpect(jsonPath("$.schedules[1].frequency").value("WEEKLY"))
                .andExpect(jsonPath("$.syncStatus").value("PENDING"));

        // 4. Owner issues manual OPEN_VALVE command
        MvcResult cmdResult = mockMvc.perform(post("/api/v1/devices/ESP-Prototype-01/commands")
                        .session(session)
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type": "OPEN_VALVE", "durationSeconds": 45, "ttlSeconds": 60}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn();

        UUID commandId = UUID.fromString(
                objectMapper.readTree(cmdResult.getResponse().getContentAsString()).get("commandId").asText()
        );

        // 5. ESP32 polls heartbeat and receives desiredConfig v2 + OPEN_VALVE command
        MvcResult hb2 = mockMvc.perform(post("/api/device/heartbeat")
                        .header("X-Device-Token", "test-device-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(initialHeartbeat))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.desiredConfig.configVersion").value(2))
                .andExpect(jsonPath("$.desiredConfig.enabled").value(true))
                .andExpect(jsonPath("$.desiredConfig.schedules[0].startTime").value("07:00"))
                .andExpect(jsonPath("$.pendingCommands[0].commandId").value(commandId.toString()))
                .andExpect(jsonPath("$.pendingCommands[0].type").value("OPEN_VALVE"))
                .andExpect(jsonPath("$.pendingCommands[0].durationSeconds").value(45))
                .andReturn();

        JsonNode hbJson = objectMapper.readTree(hb2.getResponse().getContentAsString());
        assertThat(hbJson.get("desiredConfig").get("schedules").size()).isEqualTo(1);

        // 6. ESP32 ACKs command and reports configSyncResult v2 applied
        mockMvc.perform(post("/api/device/commands/" + commandId + "/ack")
                        .header("X-Device-Token", "test-device-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "ACKED", "message": "Manual watering started", "valveCommandedOpen": true}
                                """))
                .andExpect(status().isOk());

        String appliedHeartbeat = """
                {
                  "deviceId": "ESP-Prototype-01",
                  "firmwareVersion": "1.0.0",
                  "hardwareVersion": "1.0.0",
                  "uptimeSeconds": 45,
                  "configVersion": 2,
                  "enabled": true,
                  "network": {"connected": true, "ipAddress": "192.168.31.125", "ssid": "AirFiber-BR-5G", "signalStrength": -50},
                  "rtc": {"available": true, "timeValid": true, "timezone": "Asia/Kolkata", "dateTime": "2026-12-11T10:55:15"},
                  "watering": {"active": true, "valveCommandedOpen": true, "mode": "MANUAL", "scheduleId": null, "durationSeconds": 45, "elapsedSeconds": 5, "remainingSeconds": 40},
                  "configSyncResult": {"configVersion": 2, "applied": true, "error": null}
                }
                """;

        mockMvc.perform(post("/api/device/heartbeat")
                        .header("X-Device-Token", "test-device-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(appliedHeartbeat))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.desiredConfig").doesNotExist())
                .andExpect(jsonPath("$.pendingCommands").isEmpty());

        // 7. Owner sees APPLIED config & ACKED command
        mockMvc.perform(get("/api/v1/devices/ESP-Prototype-01/config").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.syncStatus").value("APPLIED"))
                .andExpect(jsonPath("$.appliedConfigVersion").value(2));

        mockMvc.perform(get("/api/v1/devices/ESP-Prototype-01/commands").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("ACKED"));

        // 8. Edit the planner without replacing controller config v2.
        String plannerConfig = """
                {
                  "enabled": true,
                  "maxWateringDurationSeconds": 1800,
                  "heartbeatIntervalSeconds": 15,
                  "schedules": [
                    {"id": 1, "startTime": "07:00", "durationSeconds": 600, "enabled": true},
                    {"id": 2, "startTime": "09:00", "durationSeconds": 7200, "enabled": true,
                     "frequency": "ONCE", "date": "2026-12-25"},
                    {"id": 3, "startTime": "22:30", "durationSeconds": 7200, "enabled": true}
                  ]
                }
                """;
        mockMvc.perform(put("/api/v1/devices/ESP-Prototype-01/config")
                        .session(session)
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(plannerConfig))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configVersion").value(2))
                .andExpect(jsonPath("$.maxWateringDurationSeconds").value(1800))
                .andExpect(jsonPath("$.syncStatus").value("APPLIED"))
                .andExpect(jsonPath("$.schedules[1].date").value("2026-12-25"));

        mockMvc.perform(get("/api/v1/devices/ESP-Prototype-01/config").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.schedules[1].frequency").value("ONCE"))
                .andExpect(jsonPath("$.schedules[1].date").value("2026-12-25"))
                .andExpect(jsonPath("$.schedules[1].durationSeconds").value(7200))
                .andExpect(jsonPath("$.schedules[2].frequency").value("DAILY"))
                .andExpect(jsonPath("$.schedules[2].durationSeconds").value(7200));

        mockMvc.perform(post("/api/device/heartbeat")
                        .header("X-Device-Token", "test-device-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(appliedHeartbeat))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.desiredConfig").doesNotExist());

        // 9. The configured limit applies to both watering modes.
        String twoHourCommand = """
                {"type":"OPEN_VALVE","durationSeconds":7200,"ttlSeconds":60}
                """;
        mockMvc.perform(post("/api/v1/devices/ESP-Prototype-01/commands")
                        .session(session)
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(twoHourCommand))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("durationSeconds must be between 1 and 1800"));

        mockMvc.perform(put("/api/v1/devices/ESP-Prototype-01/config")
                        .session(session)
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(plannerConfig.replace("\"maxWateringDurationSeconds\": 1800", "\"maxWateringDurationSeconds\": 7200")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configVersion").value(3));

        String idleHeartbeat = appliedHeartbeat
                .replace("\"active\": true", "\"active\": false")
                .replace("\"valveCommandedOpen\": true", "\"valveCommandedOpen\": false");
        mockMvc.perform(post("/api/device/heartbeat")
                        .header("X-Device-Token", "test-device-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(idleHeartbeat))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.desiredConfig.configVersion").value(3))
                .andExpect(jsonPath("$.desiredConfig.maxWateringDurationSeconds").value(7200))
                .andExpect(jsonPath("$.desiredConfig.schedules.length()").value(2))
                .andExpect(jsonPath("$.desiredConfig.schedules[1].id").value(3))
                .andExpect(jsonPath("$.desiredConfig.schedules[1].durationSeconds").value(7200));

        // 10. Verify command expiry prevents stale delivery.
        var cmdEntity = commandRepository.findByCommandId(commandId).orElseThrow();
        assertThat(cmdEntity.getStatus()).isEqualTo(CommandStatus.ACKED);
        int expiredCount = commandService.expireStaleCommands(Instant.now().plusSeconds(600));
        assertThat(expiredCount).isZero();

        // 11. The same configured limit now allows a two-hour manual command.
        mockMvc.perform(post("/api/v1/devices/ESP-Prototype-01/commands")
                        .session(session)
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(twoHourCommand))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.durationSeconds").value(7200))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }
}
