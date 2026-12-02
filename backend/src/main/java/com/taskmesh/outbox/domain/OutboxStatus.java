package com.taskmesh.outbox.domain;

/**
 * Processing state of a transactional outbox event.
 */
public enum OutboxStatus {
    PENDING,
    PUBLISHED,
    FAILED
}
