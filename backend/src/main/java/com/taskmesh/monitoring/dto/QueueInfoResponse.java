package com.taskmesh.monitoring.dto;

/**
 * Snapshot of a RabbitMQ queue's depth and consumer count.
 */
public record QueueInfoResponse(
        String name,
        String category,
        int messageCount,
        int consumerCount,
        boolean deadLetterQueue,
        boolean available
) {
}
