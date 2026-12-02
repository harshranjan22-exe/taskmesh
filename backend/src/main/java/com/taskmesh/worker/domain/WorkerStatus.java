package com.taskmesh.worker.domain;

/**
 * Health status of a registered worker instance.
 */
public enum WorkerStatus {
    UP,
    STALE,
    STOPPED
}
