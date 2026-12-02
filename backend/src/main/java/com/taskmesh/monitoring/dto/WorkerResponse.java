package com.taskmesh.monitoring.dto;

import com.taskmesh.worker.domain.WorkerEntity;
import com.taskmesh.worker.domain.WorkerStatus;

import java.time.Instant;

/**
 * Public view of a registered worker's health, capacity, and execution counters.
 */
public record WorkerResponse(
        String id,
        String hostname,
        WorkerStatus status,
        int concurrency,
        int activeJobs,
        long processedCount,
        long failedCount,
        Instant lastHeartbeatAt,
        Instant startedAt,
        Instant stoppedAt,
        Instant updatedAt
) {
    public static WorkerResponse from(WorkerEntity entity) {
        return new WorkerResponse(
                entity.getId(),
                entity.getHostname(),
                entity.getStatus(),
                entity.getConcurrency(),
                entity.getActiveJobs(),
                entity.getProcessedCount(),
                entity.getFailedCount(),
                entity.getLastHeartbeatAt(),
                entity.getStartedAt(),
                entity.getStoppedAt(),
                entity.getUpdatedAt()
        );
    }
}
