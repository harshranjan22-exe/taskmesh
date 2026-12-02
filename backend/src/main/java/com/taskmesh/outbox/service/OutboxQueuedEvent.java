package com.taskmesh.outbox.service;

import java.util.UUID;

/**
 * Spring application event emitted after a job and its outbox row are persisted,
 * allowing immediate post-commit dispatch without risking ghost messages.
 */
public record OutboxQueuedEvent(UUID outboxEventId) {
}
