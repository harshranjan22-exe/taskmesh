package com.taskmesh.job.dto;

import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * Request body for submitting a new background job.
 */
public record CreateJobRequest(
        @NotNull(message = "Job type is required")
        JobType type,

        JobPriority priority,

        @NotNull(message = "Payload is required")
        @NotEmpty(message = "Payload must not be empty")
        Map<String, Object> payload,

        @Min(value = 1, message = "maxAttempts must be at least 1")
        @Max(value = 20, message = "maxAttempts must not exceed 20")
        Integer maxAttempts,

        @Size(max = 128, message = "idempotencyKey must not exceed 128 characters")
        String idempotencyKey
) {
    public CreateJobRequest(
            JobType type,
            JobPriority priority,
            Map<String, Object> payload,
            Integer maxAttempts
    ) {
        this(type, priority, payload, maxAttempts, null);
    }
}
