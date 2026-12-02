package com.taskmesh.job.dto;

import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobStatus;
import com.taskmesh.job.domain.JobType;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Full job representation returned for single-job lookups and mutations.
 */
public record JobResponse(
        UUID id,
        JobType type,
        JobStatus status,
        JobPriority priority,
        Map<String, Object> payload,
        int maxAttempts,
        int attemptCount,
        Map<String, Object> result,
        String lastError,
        Instant nextRetryAt,
        Instant deadAt,
        String idempotencyKey,
        Instant createdAt,
        Instant updatedAt,
        Instant startedAt,
        Instant completedAt,
        Instant cancelledAt,
        List<JobEventResponse> events
) {
    public static JobResponse from(JobEntity entity, List<JobEventResponse> events) {
        return new JobResponse(
                entity.getId(),
                entity.getType(),
                entity.getStatus(),
                entity.getPriority(),
                entity.getPayload(),
                entity.getMaxAttempts(),
                entity.getAttemptCount(),
                entity.getResult(),
                entity.getLastError(),
                entity.getNextRetryAt(),
                entity.getDeadAt(),
                entity.getIdempotencyKey(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                entity.getStartedAt(),
                entity.getCompletedAt(),
                entity.getCancelledAt(),
                events
        );
    }
}
