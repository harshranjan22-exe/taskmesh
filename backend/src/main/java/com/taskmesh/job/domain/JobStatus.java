package com.taskmesh.job.domain;

/**
 * Lifecycle states of a TaskMesh job (SPEC Section 4.C).
 */
public enum JobStatus {
    CREATED,
    QUEUED,
    PROCESSING,
    RETRY_WAIT,
    COMPLETED,
    FAILED,
    DEAD,
    CANCELLED
}
