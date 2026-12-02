package com.taskmesh.job;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "taskmesh.outbox.enabled=false")
@AutoConfigureMockMvc
@ActiveProfiles("api")
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class JobIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String authHeader;

    @BeforeEach
    void registerUser() throws Exception {
        String email = "jobtest-" + UUID.randomUUID() + "@taskmesh.local";
        MvcResult reg = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "name", "Job Test User",
                                "password", "StrongPass123!"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String token = objectMapper.readTree(reg.getResponse().getContentAsString()).get("accessToken").asText();
        authHeader = "Bearer " + token;
    }

    @Test
    void submitPersistFilterCancelAndRejectInvalidRetryEndToEnd() throws Exception {
        String createRequest = objectMapper.writeValueAsString(Map.of(
                "type", "REPORT_GENERATION",
                "priority", "HIGH",
                "payload", Map.of("title", "Quarterly Summary", "format", "CSV"),
                "maxAttempts", 4
        ));

        MvcResult createResult = mockMvc.perform(post("/api/v1/jobs")
                        .header("Authorization", authHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createRequest))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andExpect(jsonPath("$.priority").value("HIGH"))
                .andExpect(jsonPath("$.maxAttempts").value(4))
                .andExpect(jsonPath("$.events[0].eventType").value("JOB_CREATED"))
                .andReturn();

        JsonNode createdJson = objectMapper.readTree(createResult.getResponse().getContentAsString());
        UUID jobId = UUID.fromString(createdJson.get("id").asText());
        assertThat(jobId).isNotNull();

        mockMvc.perform(get("/api/v1/jobs/{id}", jobId)
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(jobId.toString()))
                .andExpect(jsonPath("$.payload.title").value("Quarterly Summary"));

        mockMvc.perform(get("/api/v1/jobs")
                        .header("Authorization", authHeader)
                        .param("status", "CREATED")
                        .param("priority", "HIGH")
                        .param("type", "REPORT_GENERATION")
                        .param("search", jobId.toString().substring(0, 8)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id=='" + jobId + "')]").exists());

        mockMvc.perform(get("/api/v1/jobs/{id}/attempts", jobId)
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$").isEmpty());

        mockMvc.perform(post("/api/v1/jobs/{id}/cancel", jobId)
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.events.length()").value(2))
                .andExpect(jsonPath("$.events[1].eventType").value("JOB_CANCELLED"));

        mockMvc.perform(post("/api/v1/jobs/{id}/retry", jobId)
                        .header("Authorization", authHeader))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }
}
