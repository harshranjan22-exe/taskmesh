package com.taskmesh.monitoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskmesh.job.domain.JobAttemptEntity;
import com.taskmesh.job.domain.JobAttemptStatus;
import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobStatus;
import com.taskmesh.job.domain.JobType;
import com.taskmesh.job.repository.JobAttemptRepository;
import com.taskmesh.job.repository.JobRepository;
import com.taskmesh.worker.domain.WorkerEntity;
import com.taskmesh.worker.domain.WorkerStatus;
import com.taskmesh.worker.repository.WorkerRepository;
import com.taskmesh.worker.service.LeaseRecoveryScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=true",
        "spring.rabbitmq.listener.simple.acknowledge-mode=manual",
        "spring.rabbitmq.listener.simple.default-requeue-rejected=false",
        "taskmesh.worker.id=worker-live-1",
        "taskmesh.worker.heartbeat-enabled=true",
        "taskmesh.worker.heartbeat-interval-ms=500",
        "taskmesh.worker.stale-threshold-seconds=15",
        "taskmesh.scheduler.poll-interval-ms=200",
        "taskmesh.lease-recovery.poll-interval-ms=5000",
        "taskmesh.dashboard.cache-enabled=true",
        "taskmesh.dashboard.cache-ttl-seconds=10"
})
@AutoConfigureMockMvc
@ActiveProfiles("api")
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class Phase5IntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    @ServiceConnection
    static RabbitMQContainer rabbitmq = new RabbitMQContainer("rabbitmq:3.13-management-alpine");

    @Container
    @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    private JobAttemptRepository jobAttemptRepository;

    @Autowired
    private WorkerRepository workerRepository;

    @Autowired
    private LeaseRecoveryScheduler leaseRecoveryScheduler;

    @Autowired
    private StringRedisTemplate redisTemplate;

    private String authHeader;
    private UUID userId;

    @BeforeEach
    void registerUser() throws Exception {
        String email = "phase5-" + UUID.randomUUID() + "@taskmesh.local";
        MvcResult reg = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "name", "Phase 5 User",
                                "password", "StrongPass123!"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode json = objectMapper.readTree(reg.getResponse().getContentAsString());
        authHeader = "Bearer " + json.get("accessToken").asText();
        userId = UUID.fromString(json.get("user").get("id").asText());
    }

    @Test
    void triggersScheduledJobAtScheduledTimeAndSupportsCancellation() throws Exception {
        Instant dueShortly = Instant.now().plusMillis(400);
        MvcResult createScheduled = mockMvc.perform(post("/api/v1/scheduled-jobs")
                        .header("Authorization", authHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "type", "TEXT_PROCESSING",
                                "priority", "HIGH",
                                "payload", Map.of("text", "scheduled taskmesh run", "operation", "UPPERCASE"),
                                "scheduledFor", dueShortly.toString()
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SCHEDULED"))
                .andReturn();

        UUID scheduledId = UUID.fromString(
                objectMapper.readTree(createScheduled.getResponse().getContentAsString()).get("id").asText()
        );

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            MvcResult res = mockMvc.perform(get("/api/v1/scheduled-jobs/{id}", scheduledId)
                            .header("Authorization", authHeader))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode scheduledJson = objectMapper.readTree(res.getResponse().getContentAsString());
            assertThat(scheduledJson.get("status").asText()).isEqualTo("TRIGGERED");
            UUID triggeredJobId = UUID.fromString(scheduledJson.get("triggeredJobId").asText());

            MvcResult jobRes = mockMvc.perform(get("/api/v1/jobs/{id}", triggeredJobId)
                            .header("Authorization", authHeader))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode jobJson = objectMapper.readTree(jobRes.getResponse().getContentAsString());
            assertThat(jobJson.get("status").asText()).isEqualTo("COMPLETED");
            assertThat(jobJson.get("result").get("transformedText").asText()).isEqualTo("SCHEDULED TASKMESH RUN");
        });

        Instant futureRun = Instant.now().plusSeconds(3600);
        MvcResult toCancel = mockMvc.perform(post("/api/v1/scheduled-jobs")
                        .header("Authorization", authHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "type", "REPORT_GENERATION",
                                "payload", Map.of("title", "Cancelled Report"),
                                "scheduledFor", futureRun.toString()
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String cancelId = objectMapper.readTree(toCancel.getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(post("/api/v1/scheduled-jobs/{id}/cancel", cancelId)
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void recoversStaleWorkerAndExpiredJobLeaseAndExposesMonitoringApis() throws Exception {
        Instant past = Instant.now().minusSeconds(120);

        WorkerEntity crashedWorker = new WorkerEntity("worker-crashed-1", "old-host", 2, past);
        workerRepository.save(crashedWorker);

        UUID stuckJobId = UUID.randomUUID();
        JobEntity stuckJob = new JobEntity(
                stuckJobId,
                JobType.TEXT_PROCESSING,
                JobStatus.CREATED,
                JobPriority.HIGH,
                Map.of("text", "recovered after crash", "operation", "UPPERCASE"),
                3,
                null,
                userId,
                past
        );
        stuckJob.markQueued(past);
        stuckJob.startProcessing("worker-crashed-1", past, past.plusSeconds(30));
        jobRepository.save(stuckJob);

        JobAttemptEntity staleAttempt = new JobAttemptEntity(
                UUID.randomUUID(), stuckJob, 1, JobAttemptStatus.RUNNING, "worker-crashed-1", past
        );
        jobAttemptRepository.save(staleAttempt);

        int recoveredCount = leaseRecoveryScheduler.recoverStaleWorkersAndLeases();
        assertThat(recoveredCount).isGreaterThanOrEqualTo(1);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            MvcResult jobRes = mockMvc.perform(get("/api/v1/jobs/{id}", stuckJobId)
                            .header("Authorization", authHeader))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode jobJson = objectMapper.readTree(jobRes.getResponse().getContentAsString());
            assertThat(jobJson.get("status").asText()).isEqualTo("COMPLETED");
            assertThat(jobJson.get("attemptCount").asInt()).isEqualTo(2);
            assertThat(jobJson.get("result").get("transformedText").asText()).isEqualTo("RECOVERED AFTER CRASH");
        });

        mockMvc.perform(get("/api/v1/workers/worker-crashed-1")
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("STALE"));

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                mockMvc.perform(get("/api/v1/workers/worker-live-1")
                                .header("Authorization", authHeader))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.status").value("UP"))
        );

        mockMvc.perform(get("/api/v1/queues")
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4));

        mockMvc.perform(get("/api/v1/dashboard/stats")
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.completedJobs").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.activeWorkers").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));

        assertThat(redisTemplate.opsForValue().get("taskmesh:dashboard:stats:" + userId)).isNotBlank();
    }
}
