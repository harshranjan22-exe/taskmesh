package com.taskmesh.scheduler.dto;

import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.Map;

/**
 * Request body for scheduling a one-time future job or recurring cron job.
 */
public record CreateScheduledJobRequest(
        @NotNull(message = "Job type is required")
        JobType type,

        JobPriority priority,

        @NotNull(message = "Payload is required")
        @NotEmpty(message = "Payload must not be empty")
        Map<String, Object> payload,

        @Min(value = 1, message = "maxAttempts must be at least 1")
        @Max(value = 20, message = "maxAttempts must not exceed 20")
        Integer maxAttempts,

        Instant scheduledFor,

        String cronExpression
) {
    public CreateScheduledJobRequest(
            JobType type,
            JobPriority priority,
            Map<String, Object> payload,
            Integer maxAttempts,
            Instant scheduledFor
    ) {
        this(type, priority, payload, maxAttempts, scheduledFor, null);
    }
}
