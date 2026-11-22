package com.habitloop.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.habitloop.common.events.EventPublisher;
import com.habitloop.common.security.JwtService;
import com.habitloop.integration.client.ActivityClient;
import com.habitloop.integration.events.StatusEventHandler;
import com.habitloop.integration.service.IngestionService;
import com.habitloop.integration.service.WebhookSignatureVerifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"habitloop.outbox.relay-delay-ms=3600000", "habitloop.outbox.min-age-seconds=0"})
@AutoConfigureMockMvc
@Testcontainers
class IntegrationServiceIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JwtService jwt;
    @Autowired WebhookSignatureVerifier signer;
    @Autowired StatusEventHandler statusHandler;
    @Autowired IngestionService ingestion;
    @MockBean EventPublisher publisher;
    @MockBean ActivityClient activityClient;

    private final UUID tenant = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();
    private final UUID activityId = UUID.randomUUID();
    private String auth;

    @BeforeEach
    void setUp() {
        auth = "Bearer " + jwt.issue(user, tenant, "u@x.io", "U", "MEMBER");
        when(activityClient.requireOwnedActivity(activityId)).thenReturn("Walk 8k steps");
    }

    private JsonNode connect(String provider) throws Exception {
        String body = """
                {"provider":"%s","timezone":"Asia/Kolkata",
                 "mappings":[{"metric":"STEPS","activityId":"%s","targetValue":8000}]}""".formatted(provider, activityId);
        String res = mvc.perform(post("/api/integrations/connections").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mappings[0].activityName").value("Walk 8k steps"))
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(res);
    }

    @Test
    void connectAndSimulatePublishesPartnerEventReceived() throws Exception {
        mvc.perform(get("/api/integrations/providers").header("Authorization", auth))
                .andExpect(jsonPath("$.length()").value(3));
        JsonNode c = connect("FITBIT_SIM");
        String id = c.get("id").asText();

        mvc.perform(post("/api/integrations/connections").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"provider\":\"FITBIT_SIM\",\"mappings\":[{\"metric\":\"STEPS\",\"activityId\":\"" + activityId + "\",\"targetValue\":1}]}"))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/integrations/connections").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"provider\":\"STRAVA_SIM\",\"mappings\":[{\"metric\":\"STEPS\",\"activityId\":\"" + activityId + "\",\"targetValue\":1}]}"))
                .andExpect(status().isBadRequest());

        mvc.perform(post("/api/integrations/connections/" + id + "/test-event").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"metric\":\"STEPS\",\"value\":9100}"))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("RECEIVED"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> data = ArgumentCaptor.forClass(Map.class);
        verify(publisher).publish(eq("PartnerEventReceived"), eq(tenant), data.capture());
        assertThat(data.getValue()).containsEntry("activityId", activityId).containsEntry("timezone", "Asia/Kolkata");
        assertThat(data.getValue().get("targetValue").toString()).isEqualTo("8000.00");

        // Other tenant cannot see or drive the connection
        String other = "Bearer " + jwt.issue(user, UUID.randomUUID(), "u@x.io", "U", "MEMBER");
        mvc.perform(post("/api/integrations/connections/" + id + "/test-event").header("Authorization", other)
                .contentType(MediaType.APPLICATION_JSON).content("{\"metric\":\"STEPS\",\"value\":1}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/integrations/connections").header("Authorization", other))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void signedWebhookIsIdempotentAndStatusTracked() throws Exception {
        JsonNode c = connect("GARMIN_SIM");
        String id = c.get("id").asText();
        String secret = c.get("webhookSecret").asText();
        String path = c.get("webhookPath").asText();
        byte[] body = "{\"metric\":\"STEPS\",\"value\":12000,\"occurredAt\":\"2025-01-10T06:30:00Z\"}"
                .getBytes(StandardCharsets.UTF_8);

        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Partner-Signature", "sha256=deadbeef").header("Idempotency-Key", "g-1"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Partner-Signature", signer.sign(secret, body)))
                .andExpect(status().isBadRequest());

        String first = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Partner-Signature", signer.sign(secret, body)).header("Idempotency-Key", "g-1"))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.duplicate").value(false))
                .andReturn().getResponse().getContentAsString();
        String eventId = mapper.readTree(first).get("id").asText();
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Partner-Signature", signer.sign(secret, body)).header("Idempotency-Key", "g-1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(true))
                .andExpect(jsonPath("$.id").value(eventId));
        verify(publisher, times(1)).publish(eq("PartnerEventReceived"), any(), any());

        // Pipeline feedback: applied, then a late/duplicate "normalized" must not move it backwards
        statusHandler.handle("PartnerEventNormalized", envelope(Map.of("partnerEventId", eventId)));
        statusHandler.handle("ActivityLogged", envelope(Map.of("source", "PARTNER", "sourceEventId", eventId)));
        statusHandler.handle("PartnerEventNormalized", envelope(Map.of("partnerEventId", eventId)));
        mvc.perform(get("/api/integrations/events").header("Authorization", auth))
                .andExpect(jsonPath("$[0].status").value("APPLIED"));
        mvc.perform(get("/api/integrations/connections").header("Authorization", auth))
                .andExpect(jsonPath("$[0].stats.APPLIED").value(1));

        // Disconnected connections refuse new events
        mvc.perform(delete("/api/integrations/connections/" + id).header("Authorization", auth))
                .andExpect(status().isNoContent());
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Partner-Signature", signer.sign(secret, body)).header("Idempotency-Key", "g-2"))
                .andExpect(status().isGone());
    }

    @Test
    void outboxRelayRepublishesAfterFailureAndRejectionIsTracked() throws Exception {
        String id = connect("FITBIT_SIM").get("id").asText();
        when(publisher.publish(eq("PartnerEventReceived"), any(), any()))
                .thenThrow(new RuntimeException("EventBridge down")).thenReturn("ok");
        String res = mvc.perform(post("/api/integrations/connections/" + id + "/test-event").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"metric\":\"ACTIVE_MINUTES\",\"value\":30,"
                                + "\"occurredAt\":\"2020-01-01T00:00:00Z\"}"))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        String eventId = mapper.readTree(res).get("id").asText();

        assertThat(ingestion.relayUnpublished()).isEqualTo(1);
        assertThat(ingestion.relayUnpublished()).isZero();
        verify(publisher, times(2)).publish(eq("PartnerEventReceived"), any(), any());

        statusHandler.handle("PartnerEventRejected", envelope(Map.of("partnerEventId", eventId, "reason", "UNMAPPED_METRIC")));
        mvc.perform(get("/api/integrations/events").header("Authorization", auth))
                .andExpect(jsonPath("$[0].status").value("REJECTED"))
                .andExpect(jsonPath("$[0].reason").value("UNMAPPED_METRIC"));
    }

    private JsonNode envelope(Map<String, String> data) {
        var root = mapper.createObjectNode();
        root.put("eventId", UUID.randomUUID().toString()).put("tenantId", tenant.toString());
        var d = root.putObject("data");
        data.forEach(d::put);
        return root;
    }
}
