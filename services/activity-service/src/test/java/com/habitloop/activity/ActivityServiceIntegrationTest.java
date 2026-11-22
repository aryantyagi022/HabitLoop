package com.habitloop.activity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.habitloop.activity.client.ChallengeClient;
import com.habitloop.activity.events.PartnerIngestHandler;
import com.habitloop.common.events.EventPublisher;
import com.habitloop.common.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ActivityServiceIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JwtService jwt;
    @Autowired PartnerIngestHandler ingest;
    @MockBean EventPublisher publisher;
    @MockBean ChallengeClient challengeClient;

    private final UUID tenant = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();

    private String token(UUID tenantId, UUID userId) {
        return "Bearer " + jwt.issue(userId, tenantId, userId + "@x.io", "U", "MEMBER");
    }

    private JsonNode createActivity(String auth, String body) throws Exception {
        String res = mvc.perform(post("/api/activities").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return mapper.readTree(res);
    }

    @Test
    void createLogAndIsolateByTenant() throws Exception {
        String auth = token(tenant, user);
        UUID challengeId = UUID.randomUUID();
        JsonNode act = createActivity(auth, """
                {"name":"Morning run","frequency":"WEEKLY","daysOfWeek":["MONDAY","WEDNESDAY","FRIDAY"],
                 "preferredTime":"07:00","durationMinutes":30,"targetValue":5000,"targetUnit":"steps",
                 "timezone":"Asia/Kolkata","challengeId":"%s"}""".formatted(challengeId));
        String id = act.get("id").asText();
        verify(challengeClient).assertAccessible(challengeId);
        assertThat(act.get("daysOfWeek").size()).isEqualTo(3);

        mvc.perform(post("/api/activities/" + id + "/logs").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"DONE\",\"time\":\"07:15\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.hourOfDay").value(7));
        verify(publisher).publish(eq("ActivityLogged"), eq(tenant), any());

        mvc.perform(get("/api/activities/today").header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].todayLog.status").value("DONE"));

        // Future dates are rejected
        mvc.perform(post("/api/activities/" + id + "/logs").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DONE\",\"date\":\"" + LocalDate.now().plusDays(3) + "\"}"))
                .andExpect(status().isBadRequest());

        // Another tenant cannot see it
        mvc.perform(get("/api/activities/" + id).header("Authorization", token(UUID.randomUUID(), user)))
                .andExpect(status().isNotFound());

        // Accepting a recommendation changes the schedule
        mvc.perform(put("/api/activities/" + id + "/schedule").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"frequency\":\"DAILY\",\"preferredTime\":\"18:30\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.preferredTime").value("18:30:00"))
                .andExpect(jsonPath("$.daysOfWeek.length()").value(7));
    }

    @Test
    void weeklyWithoutDaysIsInvalid() throws Exception {
        mvc.perform(post("/api/activities").header("Authorization", token(tenant, user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"x\",\"frequency\":\"WEEKLY\",\"preferredTime\":\"07:00\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/activities")).andExpect(status().isUnauthorized());
    }

    @Test
    void partnerEventsAreIdempotentAndOnlyUpgradeStatus() throws Exception {
        String auth = token(tenant, user);
        String id = createActivity(auth, """
                {"name":"Steps","frequency":"DAILY","preferredTime":"08:00","targetValue":8000,"timezone":"UTC"}""")
                .get("id").asText();
        LocalDate today = LocalDate.now(ZoneId.of("UTC"));

        ingest.handle("PartnerEventNormalized", event("evt-1", id, today, "PARTIAL", 4000));
        ingest.handle("PartnerEventNormalized", event("evt-1", id, today, "DONE", 9000)); // duplicate delivery
        mvc.perform(get("/api/activities/" + id + "/logs").header("Authorization", auth))
                .andExpect(jsonPath("$[0].status").value("PARTIAL"))
                .andExpect(jsonPath("$[0].value").value(4000.0));

        ingest.handle("PartnerEventNormalized", event("evt-2", id, today, "DONE", 9000));
        ingest.handle("PartnerEventNormalized", event("evt-3", id, today, "PARTIAL", 1000)); // no downgrade
        mvc.perform(get("/api/activities/" + id + "/logs").header("Authorization", auth))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("DONE"))
                .andExpect(jsonPath("$[0].value").value(9000.0))
                .andExpect(jsonPath("$[0].source").value("PARTNER"));
    }

    private JsonNode event(String eventId, String activityId, LocalDate date, String status, int value) {
        var root = mapper.createObjectNode();
        root.put("eventId", eventId).put("tenantId", tenant.toString());
        root.putObject("data").put("userId", user.toString()).put("activityId", activityId)
                .put("localDate", date.toString()).put("localHour", 9).put("status", status).put("value", value)
                .put("partnerEventId", "p-" + eventId);
        return root;
    }
}
