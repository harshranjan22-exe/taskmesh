package com.taskmesh.job.dto;

import com.taskmesh.job.domain.JobAttemptEntity;
import com.taskmesh.job.domain.JobAttemptStatus;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Represents a single worker execution attempt for a job.
 */
public record JobAttemptResponse(
        UUID id,
        UUID jobId,
        int attemptNumber,
        JobAttemptStatus status,
        String workerId,
        Instant startedAt,
        Instant finishedAt,
        Long durationMs,
        String errorCode,
        String errorMessage,
        Map<String, Object> output
) {
    public static JobAttemptResponse from(JobAttemptEntity entity) {
        return new JobAttemptResponse(
                entity.getId(),
                entity.getJob().getId(),
                entity.getAttemptNumber(),
                entity.getStatus(),
                entity.getWorkerId(),
                entity.getStartedAt(),
                entity.getFinishedAt(),
                entity.getDurationMs(),
                entity.getErrorCode(),
                entity.getErrorMessage(),
                entity.getOutput()
        );
    }
}
