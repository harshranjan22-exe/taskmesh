package com.taskmesh.scheduler.dto;

import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobType;
import com.taskmesh.scheduler.domain.ScheduledJobEntity;
import com.taskmesh.scheduler.domain.ScheduledJobStatus;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * API representation of a one-time or recurring scheduled job.
 */
public record ScheduledJobResponse(
        UUID id,
        JobType type,
        JobPriority priority,
        Map<String, Object> payload,
        int maxAttempts,
        Instant scheduledFor,
        String cronExpression,
        long runCount,
        Instant lastTriggeredAt,
        ScheduledJobStatus status,
        UUID triggeredJobId,
        Instant createdAt,
        Instant updatedAt,
        Instant triggeredAt,
        Instant cancelledAt
) {
    public ScheduledJobResponse(
            UUID id,
            JobType type,
            JobPriority priority,
            Map<String, Object> payload,
            int maxAttempts,
            Instant scheduledFor,
            ScheduledJobStatus status,
            UUID triggeredJobId,
            Instant createdAt,
            Instant updatedAt,
            Instant triggeredAt,
            Instant cancelledAt
    ) {
        this(id, type, priority, payload, maxAttempts, scheduledFor, null, 0L, null,
                status, triggeredJobId, createdAt, updatedAt, triggeredAt, cancelledAt);
    }

    public static ScheduledJobResponse from(ScheduledJobEntity entity) {
        return new ScheduledJobResponse(
                entity.getId(),
                entity.getJobType(),
                entity.getPriority(),
                entity.getPayload(),
                entity.getMaxAttempts(),
                entity.getScheduledFor(),
                entity.getCronExpression(),
                entity.getRunCount(),
                entity.getLastTriggeredAt(),
                entity.getStatus(),
                entity.getTriggeredJobId(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                entity.getTriggeredAt(),
                entity.getCancelledAt()
        );
    }
}
