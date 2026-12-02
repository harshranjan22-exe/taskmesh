package com.taskmesh.job.dto;

/**
 * Wraps the outcome of job submission, distinguishing new creation from idempotent replay.
 */
public record JobSubmissionResult(
        JobResponse job,
        boolean idempotentReplay
) {
}
