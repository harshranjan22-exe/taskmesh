package com.taskmesh.job.dto;

import com.taskmesh.job.domain.JobEventEntity;
import com.taskmesh.job.domain.JobStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Represents a single state transition event in a job's audit history.
 */
public record JobEventResponse(
        UUID id,
        JobStatus fromStatus,
        JobStatus toStatus,
        String eventType,
        String message,
        Instant createdAt
) {
    public static JobEventResponse from(JobEventEntity entity) {
        return new JobEventResponse(
                entity.getId(),
                entity.getFromStatus(),
                entity.getToStatus(),
                entity.getEventType(),
                entity.getMessage(),
                entity.getCreatedAt()
        );
    }
}
