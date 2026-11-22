package com.habitloop.user;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class UserServiceIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    private JsonNode register(String email, String tenantName, String joinCode) throws Exception {
        String body = mapper.writeValueAsString(new java.util.HashMap<String, Object>() {{
            put("email", email); put("password", "password123"); put("displayName", email.split("@")[0]);
            put("timezone", "Asia/Kolkata"); put("tenantName", tenantName); put("tenantJoinCode", joinCode);
        }});
        String res = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return mapper.readTree(res);
    }

    @Test
    void registerJoinLoginAndTenantIsolation() throws Exception {
        JsonNode admin = register("admin@acme.io", "Acme Runners", null);
        assertThat(admin.at("/user/role").asText()).isEqualTo("ADMIN");
        String joinCode = admin.at("/tenant/joinCode").asText();
        assertThat(joinCode).hasSize(8);

        JsonNode member = register("member@acme.io", null, joinCode);
        assertThat(member.at("/user/role").asText()).isEqualTo("MEMBER");
        assertThat(member.at("/tenant/id").asText()).isEqualTo(admin.at("/tenant/id").asText());
        assertThat(member.at("/tenant/joinCode").isNull()).isTrue();

        JsonNode other = register("solo@other.io", "Other Co", null);

        mvc.perform(get("/api/users").header("Authorization", "Bearer " + admin.get("token").asText()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        // A user from another tenant can't be read even with a valid token
        mvc.perform(get("/api/users/" + admin.at("/user/id").asText())
                        .header("Authorization", "Bearer " + other.get("token").asText()))
                .andExpect(status().isNotFound());

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"member@acme.io\",\"password\":\"password123\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.token").isNotEmpty());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"member@acme.io\",\"password\":\"wrong-password\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void duplicateEmailAndMissingTokenAreRejected() throws Exception {
        register("dup@x.io", "X", null);
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"dup@x.io\",\"password\":\"password123\",\"displayName\":\"d\"}"))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/users/me")).andExpect(status().isUnauthorized());
    }
}
