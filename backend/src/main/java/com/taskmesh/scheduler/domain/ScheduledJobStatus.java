package com.taskmesh.scheduler.domain;

/**
 * Lifecycle states of a one-time scheduled job.
 */
public enum ScheduledJobStatus {
    SCHEDULED,
    TRIGGERED,
    CANCELLED
}
