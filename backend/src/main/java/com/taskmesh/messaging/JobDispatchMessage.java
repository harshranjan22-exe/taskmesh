package com.taskmesh.messaging;

import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobType;

import java.util.UUID;

/**
 * Message payload published to RabbitMQ for worker consumption.
 */
public record JobDispatchMessage(
        UUID jobId,
        JobType type,
        JobPriority priority
) {
}
