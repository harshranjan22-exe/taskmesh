package com.taskmesh.job.domain;

/**
 * Execution outcome status for an individual job attempt.
 */
public enum JobAttemptStatus {
    RUNNING,
    SUCCEEDED,
    FAILED,
    TIMED_OUT
}
