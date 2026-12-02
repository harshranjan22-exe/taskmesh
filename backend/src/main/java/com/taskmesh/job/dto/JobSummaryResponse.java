package com.taskmesh.job.dto;

import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobStatus;
import com.taskmesh.job.domain.JobType;

import java.time.Instant;
import java.util.UUID;

/**
 * Lightweight job projection used in paginated list responses.
 */
public record JobSummaryResponse(
        UUID id,
        JobType type,
        JobStatus status,
        JobPriority priority,
        int maxAttempts,
        int attemptCount,
        String lastError,
        Instant createdAt,
        Instant updatedAt,
        Instant completedAt,
        Instant cancelledAt
) {
    public static JobSummaryResponse from(JobEntity entity) {
        return new JobSummaryResponse(
                entity.getId(),
                entity.getType(),
                entity.getStatus(),
                entity.getPriority(),
                entity.getMaxAttempts(),
                entity.getAttemptCount(),
                entity.getLastError(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                entity.getCompletedAt(),
                entity.getCancelledAt()
        );
    }
}
