package com.taskmesh.monitoring.realtime;

import java.time.Instant;
import java.util.UUID;

/**
 * Lightweight real-time notification broadcast across Redis Pub/Sub and SSE clients.
 */
public record RealtimeJobEvent(
        String kind,
        UUID id,
        UUID workflowId,
        UUID userId,
        String type,
        String status,
        String message,
        Instant timestamp
) {
}
