package com.taskmesh.job.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskmesh.common.exception.IdempotencyConflictException;
import com.taskmesh.common.exception.InvalidJobStateException;
import com.taskmesh.common.exception.ResourceNotFoundException;
import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobStatus;
import com.taskmesh.job.domain.JobType;
import com.taskmesh.job.dto.JobResponse;
import com.taskmesh.job.dto.JobSubmissionResult;
import com.taskmesh.job.dto.JobSummaryResponse;
import com.taskmesh.job.dto.PageResponse;
import com.taskmesh.job.service.JobService;
import com.taskmesh.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
        controllers = JobController.class,
        excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = SecurityConfig.class)
)
@AutoConfigureMockMvc(addFilters = false)
class JobControllerTest {

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private JobService jobService;

    @Test
    void createJobReturns201AndLocationHeader() throws Exception {
        UUID id = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-01T10:00:00Z");
        JobResponse response = new JobResponse(
                id, JobType.REPORT_GENERATION, JobStatus.CREATED, JobPriority.HIGH,
                Map.of("report", "sales"), 5, 0, null, null,
                null, null, null,
                now, now, null, null, null, List.of()
        );
        when(jobService.submitJob(any(), isNull())).thenReturn(new JobSubmissionResult(response, false));

        String body = objectMapper.writeValueAsString(Map.of(
                "type", "REPORT_GENERATION",
                "priority", "HIGH",
                "payload", Map.of("report", "sales"),
                "maxAttempts", 5
        ));

        mockMvc.perform(post("/api/v1/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/v1/jobs/" + id))
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andExpect(jsonPath("$.priority").value("HIGH"));
    }

    @Test
    void idempotentReplayReturns200WithReplayHeader() throws Exception {
        UUID id = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-01T10:00:00Z");
        JobResponse existing = new JobResponse(
                id, JobType.TEXT_PROCESSING, JobStatus.QUEUED, JobPriority.MEDIUM,
                Map.of("text", "hi"), 3, 0, null, null,
                null, null, "req-123",
                now, now, null, null, null, List.of()
        );
        when(jobService.submitJob(any(), eq("req-123"))).thenReturn(new JobSubmissionResult(existing, true));

        mockMvc.perform(post("/api/v1/jobs")
                        .header("Idempotency-Key", "req-123")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "type", "TEXT_PROCESSING",
                                "payload", Map.of("text", "hi")
                        ))))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotency-Replay", "true"))
                .andExpect(jsonPath("$.id").value(id.toString()));
    }

    @Test
    void idempotencyConflictReturns409() throws Exception {
        when(jobService.submitJob(any(), eq("req-123")))
                .thenThrow(new IdempotencyConflictException("Idempotency key reused with different payload"));

        mockMvc.perform(post("/api/v1/jobs")
                        .header("Idempotency-Key", "req-123")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "type", "TEXT_PROCESSING",
                                "payload", Map.of("text", "different")
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void createJobRejectsInvalidPayloadWith400() throws Exception {
        String invalidBody = """
                {
                  "priority": "HIGH",
                  "payload": {},
                  "maxAttempts": 0
                }
                """;

        mockMvc.perform(post("/api/v1/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors.type").exists())
                .andExpect(jsonPath("$.fieldErrors.payload").exists())
                .andExpect(jsonPath("$.fieldErrors.maxAttempts").exists());
    }

    @Test
    void listJobsSupportsFilteringAndPagination() throws Exception {
        UUID id = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-01T10:00:00Z");
        PageResponse<JobSummaryResponse> page = new PageResponse<>(
                List.of(new JobSummaryResponse(
                        id, JobType.TEXT_PROCESSING, JobStatus.CREATED, JobPriority.LOW,
                        3, 0, null, now, now, null, null
                )),
                0, 10, 1, 1, true, true
        );
        when(jobService.listJobs(eq(JobStatus.CREATED), eq(JobPriority.LOW), any())).thenReturn(page);

        mockMvc.perform(get("/api/v1/jobs")
                        .param("status", "CREATED")
                        .param("priority", "LOW")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(id.toString()))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void getMissingJobReturns404() throws Exception {
        UUID id = UUID.randomUUID();
        when(jobService.getJob(id)).thenThrow(new ResourceNotFoundException("Job not found: " + id));

        mockMvc.perform(get("/api/v1/jobs/{id}", id))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void retryIneligibleJobReturns409() throws Exception {
        UUID id = UUID.randomUUID();
        when(jobService.retryJob(id)).thenThrow(new InvalidJobStateException("Job cannot be retried"));

        mockMvc.perform(post("/api/v1/jobs/{id}/retry", id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }
}
