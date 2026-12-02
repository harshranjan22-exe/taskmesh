package com.taskmesh.worker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskmesh.job.domain.JobAttemptEntity;
import com.taskmesh.job.repository.JobAttemptRepository;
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
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=true",
        "spring.rabbitmq.listener.simple.acknowledge-mode=manual",
        "spring.rabbitmq.listener.simple.concurrency=3",
        "spring.rabbitmq.listener.simple.max-concurrency=3",
        "spring.rabbitmq.listener.simple.default-requeue-rejected=false",
        "taskmesh.worker.id=worker-concurrent-pool"
})
@AutoConfigureMockMvc
@ActiveProfiles("api")
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ConcurrentWorkersIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    @ServiceConnection
    static RabbitMQContainer rabbitmq = new RabbitMQContainer("rabbitmq:3.13-management-alpine");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JobAttemptRepository jobAttemptRepository;

    private String authHeader;

    @BeforeEach
    void registerUser() throws Exception {
        MvcResult reg = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "concurrent-" + UUID.randomUUID() + "@taskmesh.local",
                                "name", "Concurrency Tester",
                                "password", "StrongPass123!"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        authHeader = "Bearer " + objectMapper.readTree(reg.getResponse().getContentAsString())
                .get("accessToken").asText();
    }

    @Test
    void processesIndependentJobsConcurrentlyWithOverlappingExecutionWindows() throws Exception {
        UUID job1 = submitDelayedTextJob("job one");
        UUID job2 = submitDelayedTextJob("job two");
        UUID job3 = submitDelayedTextJob("job three");
        List<UUID> jobIds = List.of(job1, job2, job3);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            for (UUID jobId : jobIds) {
                MvcResult res = mockMvc.perform(get("/api/v1/jobs/{id}", jobId)
                                .header("Authorization", authHeader))
                        .andExpect(status().isOk())
                        .andReturn();
                JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
                assertThat(json.get("status").asText()).isEqualTo("COMPLETED");
            }
        });

        List<JobAttemptEntity> attempts = jobIds.stream()
                .flatMap(id -> jobAttemptRepository.findByJobIdOrderByAttemptNumberAsc(id).stream())
                .toList();
        assertThat(attempts).hasSize(3);

        // If all 3 overlapped in time, the latest start is strictly before the earliest finish
        Instant latestStart = attempts.stream().map(JobAttemptEntity::getStartedAt).max(Instant::compareTo).orElseThrow();
        Instant earliestFinish = attempts.stream().map(JobAttemptEntity::getFinishedAt).min(Instant::compareTo).orElseThrow();
        assertThat(latestStart).isBefore(earliestFinish);
    }

    private UUID submitDelayedTextJob(String text) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/jobs")
                        .header("Authorization", authHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "type", "TEXT_PROCESSING",
                                "priority", "HIGH",
                                "payload", Map.of("text", text, "delayMs", 500)
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText());
    }
}
