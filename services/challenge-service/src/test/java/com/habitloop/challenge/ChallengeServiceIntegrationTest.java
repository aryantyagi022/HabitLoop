package com.habitloop.challenge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.habitloop.challenge.events.ActivityFeedHandler;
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
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ChallengeServiceIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JwtService jwt;
    @Autowired ActivityFeedHandler feedHandler;
    @MockBean EventPublisher publisher;

    private final UUID tenant = UUID.randomUUID();
    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    private String token(UUID tenantId, UUID userId, String name) {
        return "Bearer " + jwt.issue(userId, tenantId, name.toLowerCase() + "@x.io", name, "MEMBER");
    }

    private String create(String auth, String visibility) throws Exception {
        String body = """
                {"name":"30 day run","visibility":"%s","startDate":"%s","endDate":"%s","targetPerWeek":4}"""
                .formatted(visibility, LocalDate.now().minusDays(1), LocalDate.now().plusDays(29));
        String res = mvc.perform(post("/api/challenges").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.myRole").value("OWNER"))
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(res).get("id").asText();
    }

    @Test
    void publicChallengeJoinAndFeed() throws Exception {
        String a = token(tenant, alice, "Alice"), b = token(tenant, bob, "Bob");
        String id = create(a, "PUBLIC");

        mvc.perform(get("/api/challenges").header("Authorization", b))
                .andExpect(jsonPath("$[0].id").value(id)).andExpect(jsonPath("$[0].joined").value(false));
        mvc.perform(post("/api/challenges/" + id + "/join").header("Authorization", b))
                .andExpect(status().isOk()).andExpect(jsonPath("$.participantCount").value(2));
        mvc.perform(post("/api/challenges/" + id + "/join").header("Authorization", b))
                .andExpect(jsonPath("$.participantCount").value(2)); // idempotent

        // Another tenant cannot see it at all
        mvc.perform(get("/api/challenges/" + id).header("Authorization", token(UUID.randomUUID(), bob, "Bob")))
                .andExpect(status().isNotFound());

        JsonNode evt = activityLogged("e-1", id, bob, "DONE", "PARTNER");
        feedHandler.handle("ActivityLogged", evt);
        feedHandler.handle("ActivityLogged", evt); // duplicate delivery
        mvc.perform(get("/api/challenges/" + id + "/feed").header("Authorization", a))
                .andExpect(jsonPath("$[0].type").value("CHECK_IN"))
                .andExpect(jsonPath("$[0].message").value("Bob completed Morning run (synced from device)"))
                .andExpect(jsonPath("$[1].type").value("JOINED"))
                .andExpect(jsonPath("$.length()").value(3));

        // Owner cannot leave; member can
        mvc.perform(post("/api/challenges/" + id + "/leave").header("Authorization", a)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/challenges/" + id + "/leave").header("Authorization", b)).andExpect(status().isNoContent());
    }

    @Test
    void privateChallengeRequiresInvite() throws Exception {
        String a = token(tenant, alice, "Alice"), b = token(tenant, bob, "Bob");
        String id = create(a, "PRIVATE");

        mvc.perform(get("/api/challenges/" + id).header("Authorization", b)).andExpect(status().isNotFound());
        mvc.perform(post("/api/challenges/" + id + "/join").header("Authorization", b)).andExpect(status().isNotFound());

        mvc.perform(post("/api/challenges/" + id + "/invites").header("Authorization", b)
                .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"carol@x.io\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/challenges/" + id + "/invites").header("Authorization", a)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"Bob@x.io\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"));

        String invites = mvc.perform(get("/api/challenges/invites").header("Authorization", b))
                .andExpect(jsonPath("$[0].challengeName").value("30 day run"))
                .andReturn().getResponse().getContentAsString();
        String inviteId = mapper.readTree(invites).get(0).get("id").asText();

        mvc.perform(get("/api/challenges/" + id).header("Authorization", b))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pendingInviteId").value(inviteId));

        // Alice cannot accept Bob's invite
        mvc.perform(post("/api/challenges/invites/" + inviteId + "/accept").header("Authorization", a))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/challenges/invites/" + inviteId + "/accept").header("Authorization", b))
                .andExpect(status().isOk()).andExpect(jsonPath("$.joined").value(true));
        mvc.perform(post("/api/challenges/invites/" + inviteId + "/accept").header("Authorization", b))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/challenges/" + id + "/participants").header("Authorization", b))
                .andExpect(jsonPath("$.length()").value(2));
    }

    private JsonNode activityLogged(String eventId, String challengeId, UUID user, String status, String source) {
        var root = mapper.createObjectNode();
        root.put("eventId", eventId).put("tenantId", tenant.toString());
        root.putObject("data").put("challengeId", challengeId).put("userId", user.toString())
                .put("activityName", "Morning run").put("date", LocalDate.now().toString())
                .put("status", status).put("source", source);
        return root;
    }
}
