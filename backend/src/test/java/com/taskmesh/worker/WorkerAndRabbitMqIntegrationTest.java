package com.taskmesh.worker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobType;
import com.taskmesh.messaging.JobDispatchMessage;
import com.taskmesh.messaging.RabbitMqConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=true",
        "spring.rabbitmq.listener.simple.acknowledge-mode=manual",
        "spring.rabbitmq.listener.simple.default-requeue-rejected=false",
        "taskmesh.worker.id=worker-integration-1",
        "taskmesh.retry.poll-interval-ms=200",
        "taskmesh.retry.initial-delay-ms=200",
        "taskmesh.retry.multiplier=2.0",
        "taskmesh.retry.max-delay-ms=1000"
})
@AutoConfigureMockMvc
@ActiveProfiles("api")
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class WorkerAndRabbitMqIntegrationTest {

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
    private RabbitTemplate rabbitTemplate;

    private String authHeader;

    @BeforeEach
    void registerUser() throws Exception {
        String email = "worker-test-" + UUID.randomUUID() + "@taskmesh.local";
        MvcResult reg = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "name", "Worker Integration User",
                                "password", "StrongPass123!"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        authHeader = "Bearer " + objectMapper.readTree(reg.getResponse().getContentAsString())
                .get("accessToken").asText();
    }

    @Test
    void submitsDispatchesExecutesAndDeduplicatesWorkerDeliveries() throws Exception {
        UUID reportJobId = submitJob(Map.of(
                "type", "REPORT_GENERATION",
                "priority", "HIGH",
                "payload", Map.of(
                        "title", "Weekly Metrics",
                        "format", "CSV",
                        "records", List.of(Map.of("amount", 10), Map.of("amount", 30))
                )
        ));

        UUID textJobId = submitJob(Map.of(
                "type", "TEXT_PROCESSING",
                "priority", "MEDIUM",
                "payload", Map.of(
                        "text", "Distributed TaskMesh worker queue",
                        "operation", "UPPERCASE"
                )
        ));

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            JsonNode reportJob = fetchJob(reportJobId);
            assertThat(reportJob.get("status").asText()).isEqualTo("COMPLETED");
            assertThat(reportJob.get("attemptCount").asInt()).isEqualTo(1);
            assertThat(reportJob.get("result").get("metrics").get("sum").asDouble()).isEqualTo(40.0);

            JsonNode textJob = fetchJob(textJobId);
            assertThat(textJob.get("status").asText()).isEqualTo("COMPLETED");
            assertThat(textJob.get("result").get("transformedText").asText())
                    .isEqualTo("DISTRIBUTED TASKMESH WORKER QUEUE");
        });

        rabbitTemplate.convertAndSend(
                RabbitMqConfig.JOBS_EXCHANGE,
                RabbitMqConfig.MEDIUM_ROUTING_KEY,
                new JobDispatchMessage(textJobId, JobType.TEXT_PROCESSING, JobPriority.MEDIUM)
        );
        Thread.sleep(400);

        JsonNode textJobAfterDuplicate = fetchJob(textJobId);
        assertThat(textJobAfterDuplicate.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(textJobAfterDuplicate.get("attemptCount").asInt()).isEqualTo(1);

        mockMvc.perform(get("/api/v1/jobs/{id}/attempts", reportJobId)
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("SUCCEEDED"))
                .andExpect(jsonPath("$[0].workerId").value("worker-integration-1"));

        mockMvc.perform(post("/api/v1/jobs/{id}/retry", reportJobId)
                        .header("Authorization", authHeader))
                .andExpect(status().isConflict());
    }

    @Test
    void retriesWithBackoffUntilDeadThenRoutesToDlqAndSupportsManualRetry() throws Exception {
        UUID failingJobId = submitJob(Map.of(
                "type", "REPORT_GENERATION",
                "priority", "LOW",
                "maxAttempts", 3,
                "payload", Map.of("simulateFailure", true)
        ));

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            JsonNode job = fetchJob(failingJobId);
            assertThat(job.get("status").asText()).isEqualTo("DEAD");
            assertThat(job.get("attemptCount").asInt()).isEqualTo(3);
            assertThat(job.get("deadAt").isNull()).isFalse();
            assertThat(job.get("lastError").asText()).contains("Simulated report generation failure");
        });

        mockMvc.perform(get("/api/v1/jobs/{id}/attempts", failingJobId)
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].status").value("FAILED"))
                .andExpect(jsonPath("$[2].attemptNumber").value(3));

        Object deadLettered = rabbitTemplate.receiveAndConvert(RabbitMqConfig.DLQ_QUEUE, 5000);
        assertThat(deadLettered).isNotNull();

        mockMvc.perform(post("/api/v1/jobs/{id}/retry", failingJobId)
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$.maxAttempts").value(4));

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            JsonNode job = fetchJob(failingJobId);
            assertThat(job.get("attemptCount").asInt()).isEqualTo(4);
            assertThat(job.get("status").asText()).isEqualTo("DEAD");
        });

        Object secondDeadLetter = rabbitTemplate.receiveAndConvert(RabbitMqConfig.DLQ_QUEUE, 5000);
        assertThat(secondDeadLetter).isNotNull();
    }

    @Test
    void nonRetryableFailureMovesImmediatelyToDeadWithoutRetrying() throws Exception {
        UUID permanentFailId = submitJob(Map.of(
                "type", "REPORT_GENERATION",
                "priority", "LOW",
                "maxAttempts", 3,
                "payload", Map.of("simulateNonRetryableFailure", true)
        ));

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            JsonNode job = fetchJob(permanentFailId);
            assertThat(job.get("status").asText()).isEqualTo("DEAD");
            assertThat(job.get("attemptCount").asInt()).isEqualTo(1);
        });

        Object deadLettered = rabbitTemplate.receiveAndConvert(RabbitMqConfig.DLQ_QUEUE, 5000);
        assertThat(deadLettered).isNotNull();
    }

    @Test
    void enforcesRequestLevelIdempotencyAcrossReplaysAndConflicts() throws Exception {
        String key = "idem-" + UUID.randomUUID();
        String firstBody = """
                {
                  "type": "TEXT_PROCESSING",
                  "priority": "MEDIUM",
                  "payload": { "text": "hello idempotency", "operation": "LOWERCASE" }
                }
                """;

        MvcResult firstResult = mockMvc.perform(post("/api/v1/jobs")
                        .header("Authorization", authHeader)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(firstBody))
                .andExpect(status().isCreated())
                .andReturn();
        String firstJobId = objectMapper.readTree(firstResult.getResponse().getContentAsString()).get("id").asText();

        String replayBody = """
                {
                  "type": "TEXT_PROCESSING",
                  "priority": "MEDIUM",
                  "payload": { "operation": "LOWERCASE", "text": "hello idempotency" }
                }
                """;
        mockMvc.perform(post("/api/v1/jobs")
                        .header("Authorization", authHeader)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(replayBody))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotency-Replay", "true"))
                .andExpect(jsonPath("$.id").value(firstJobId));

        String conflictBody = """
                {
                  "type": "TEXT_PROCESSING",
                  "priority": "MEDIUM",
                  "payload": { "text": "different payload", "operation": "LOWERCASE" }
                }
                """;
        mockMvc.perform(post("/api/v1/jobs")
                        .header("Authorization", authHeader)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conflictBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    private UUID submitJob(Map<String, Object> body) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/jobs")
                        .header("Authorization", authHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return UUID.fromString(json.get("id").asText());
    }

    private JsonNode fetchJob(UUID id) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/jobs/{id}", id)
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
