package com.taskmesh.monitoring.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskmesh.common.exception.InvalidJobStateException;
import com.taskmesh.common.exception.ResourceNotFoundException;
import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobType;
import com.taskmesh.monitoring.dto.DashboardStatsResponse;
import com.taskmesh.monitoring.dto.QueueInfoResponse;
import com.taskmesh.monitoring.dto.WorkerResponse;
import com.taskmesh.monitoring.service.DashboardStatsService;
import com.taskmesh.monitoring.service.QueueMonitorService;
import com.taskmesh.monitoring.service.WorkerQueryService;
import com.taskmesh.scheduler.controller.ScheduledJobController;
import com.taskmesh.scheduler.domain.ScheduledJobStatus;
import com.taskmesh.scheduler.dto.ScheduledJobResponse;
import com.taskmesh.scheduler.service.ScheduledJobService;
import com.taskmesh.security.SecurityConfig;
import com.taskmesh.worker.domain.WorkerStatus;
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
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
        controllers = {
                QueueController.class,
                WorkerController.class,
                DashboardController.class,
                ScheduledJobController.class
        },
        excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = SecurityConfig.class)
)
@AutoConfigureMockMvc(addFilters = false)
class MonitoringAndSchedulerControllerTest {

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private QueueMonitorService queueMonitorService;

    @MockitoBean
    private WorkerQueryService workerQueryService;

    @MockitoBean
    private DashboardStatsService dashboardStatsService;

    @MockitoBean
    private ScheduledJobService scheduledJobService;

    @Test
    void returnsQueuesWorkersAndDashboardStats() throws Exception {
        Instant now = Instant.parse("2026-12-02T10:00:00Z");

        when(queueMonitorService.getQueues()).thenReturn(List.of(
                new QueueInfoResponse("taskmesh.jobs.high", "HIGH", 3, 2, false, true),
                new QueueInfoResponse("taskmesh.jobs.dlq", "DLQ", 1, 0, true, true)
        ));
        when(workerQueryService.listWorkers()).thenReturn(List.of(
                new WorkerResponse("worker-1", "host-a", WorkerStatus.UP, 2, 1, 10, 0, now, now, null, now)
        ));
        when(workerQueryService.getWorker("missing")).thenThrow(new ResourceNotFoundException("Worker not found"));
        when(dashboardStatsService.getStats()).thenReturn(new DashboardStatsResponse(
                12, 2, 1, 8, 0, 1, 0, 45.5, 8, 0.13, 3, 1, 1, 1, List.of(), now
        ));

        mockMvc.perform(get("/api/v1/queues"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("taskmesh.jobs.high"))
                .andExpect(jsonPath("$[0].messageCount").value(3));

        mockMvc.perform(get("/api/v1/workers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("worker-1"))
                .andExpect(jsonPath("$[0].status").value("UP"));

        mockMvc.perform(get("/api/v1/workers/missing"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/dashboard/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalJobs").value(12))
                .andExpect(jsonPath("$.activeWorkers").value(1))
                .andExpect(jsonPath("$.dlqDepth").value(1));
    }

    @Test
    void schedulesAndHandlesCancelConflict() throws Exception {
        UUID id = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-02T10:00:00Z");
        Instant scheduledFor = now.plusSeconds(60);

        ScheduledJobResponse created = new ScheduledJobResponse(
                id, JobType.TEXT_PROCESSING, JobPriority.HIGH, Map.of("text", "scheduled"),
                3, scheduledFor, ScheduledJobStatus.SCHEDULED, null, now, now, null, null
        );
        when(scheduledJobService.createScheduledJob(any())).thenReturn(created);
        when(scheduledJobService.cancelScheduledJob(id))
                .thenThrow(new InvalidJobStateException("Already triggered"));

        mockMvc.perform(post("/api/v1/scheduled-jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "type", "TEXT_PROCESSING",
                                "priority", "HIGH",
                                "payload", Map.of("text", "scheduled"),
                                "scheduledFor", scheduledFor.toString()
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.status").value("SCHEDULED"));

        mockMvc.perform(post("/api/v1/scheduled-jobs/{id}/cancel", id))
                .andExpect(status().isConflict());
    }
}
