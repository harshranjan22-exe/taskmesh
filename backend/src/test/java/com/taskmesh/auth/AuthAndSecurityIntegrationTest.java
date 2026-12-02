package com.taskmesh.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskmesh.auth.domain.UserEntity;
import com.taskmesh.auth.domain.UserRole;
import com.taskmesh.auth.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "taskmesh.outbox.enabled=false",
        "taskmesh.retry.enabled=false",
        "taskmesh.lease-recovery.enabled=false",
        "taskmesh.scheduler.enabled=false",
        "taskmesh.rate-limit.requests-per-minute=100"
})
@AutoConfigureMockMvc
@ActiveProfiles("api")
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AuthAndSecurityIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void registersLogsInProtectsSecretsAndRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/jobs"))
                .andExpect(status().isUnauthorized());

        String email = "alice-" + UUID.randomUUID() + "@taskmesh.local";
        MvcResult regResult = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "name", "Alice Engineer",
                                "password", "SecurePass99!"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.user.email").value(email))
                .andExpect(jsonPath("$.user.role").value("USER"))
                .andReturn();

        String regBody = regResult.getResponse().getContentAsString();
        assertThat(regBody).doesNotContain("passwordHash");
        assertThat(regBody).doesNotContain("SecurePass99!");

        // Duplicate email rejected
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "name", "Alice Clone",
                                "password", "SecurePass99!"
                        ))))
                .andExpect(status().isConflict());

        // Bad password rejected
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", "WrongPassword!"
                        ))))
                .andExpect(status().isUnauthorized());

        // Valid login + /me
        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", "SecurePass99!"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        String token = objectMapper.readTree(loginResult.getResponse().getContentAsString())
                .get("accessToken").asText();

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void isolatesJobsPerUserAndAllowsAdminOverride() throws Exception {
        String aliceToken = registerAndGetToken("alice-" + UUID.randomUUID() + "@taskmesh.local", "Alice");
        String bobToken = registerAndGetToken("bob-" + UUID.randomUUID() + "@taskmesh.local", "Bob");

        // Alice creates a job
        MvcResult aliceCreate = mockMvc.perform(post("/api/v1/jobs")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "shared-key-name")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "type", "TEXT_PROCESSING",
                                "payload", Map.of("text", "alice secret text")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String aliceJobId = objectMapper.readTree(aliceCreate.getResponse().getContentAsString()).get("id").asText();

        // Bob using the exact same Idempotency-Key with his own payload gets his own job (per-user scope)
        mockMvc.perform(post("/api/v1/jobs")
                        .header("Authorization", "Bearer " + bobToken)
                        .header("Idempotency-Key", "shared-key-name")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "type", "TEXT_PROCESSING",
                                "payload", Map.of("text", "bob separate text")
                        ))))
                .andExpect(status().isCreated());

        // Bob cannot view, view attempts, cancel, or retry Alice's job -> 403 Forbidden
        mockMvc.perform(get("/api/v1/jobs/{id}", aliceJobId)
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/jobs/{id}/attempts", aliceJobId)
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/jobs/{id}/cancel", aliceJobId)
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/jobs/{id}/retry", aliceJobId)
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isForbidden());

        // Bob's job list must not contain Alice's job
        mockMvc.perform(get("/api/v1/jobs")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id=='" + aliceJobId + "')]").isEmpty());

        // ADMIN can inspect Alice's job
        String adminEmail = "admin-" + UUID.randomUUID() + "@taskmesh.local";
        userRepository.save(new UserEntity(
                UUID.randomUUID(), adminEmail, "Admin",
                passwordEncoder.encode("AdminPass123!"), UserRole.ADMIN, Instant.now()
        ));
        MvcResult adminLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", adminEmail,
                                "password", "AdminPass123!"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        String adminToken = objectMapper.readTree(adminLogin.getResponse().getContentAsString())
                .get("accessToken").asText();

        mockMvc.perform(get("/api/v1/jobs/{id}", aliceJobId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(aliceJobId));
    }

    @Test
    void supportsApiKeyAuthenticationAndRevocationWithoutExposingHash() throws Exception {
        String token = registerAndGetToken("apikey-" + UUID.randomUUID() + "@taskmesh.local", "Key Owner");

        MvcResult keyCreate = mockMvc.perform(post("/api/v1/api-keys")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "ci-runner"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.rawKey").isNotEmpty())
                .andReturn();

        JsonNode keyJson = objectMapper.readTree(keyCreate.getResponse().getContentAsString());
        String keyId = keyJson.get("apiKey").get("id").asText();
        String rawKey = keyJson.get("rawKey").asText();
        assertThat(rawKey).startsWith("tm_");

        String listBody = mockMvc.perform(get("/api/v1/api-keys")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("ci-runner"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(listBody).doesNotContain("keyHash");
        assertThat(listBody).doesNotContain(rawKey);

        // Authenticate job submission using X-API-Key
        mockMvc.perform(post("/api/v1/jobs")
                        .header("X-API-Key", rawKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "type", "REPORT_GENERATION",
                                "payload", Map.of("title", "API Key Report")
                        ))))
                .andExpect(status().isCreated());

        // Revoke key -> subsequent X-API-Key call must fail with 401
        mockMvc.perform(post("/api/v1/api-keys/{id}/revoke", keyId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revoked").value(true));

        mockMvc.perform(get("/api/v1/jobs")
                        .header("X-API-Key", rawKey))
                .andExpect(status().isUnauthorized());
    }

    private String registerAndGetToken(String email, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "name", name,
                                "password", "StrongPass123!"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
    }
}
