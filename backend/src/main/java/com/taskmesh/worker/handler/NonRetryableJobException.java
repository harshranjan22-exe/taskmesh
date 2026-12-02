package com.taskmesh.worker.handler;

/**
 * Marker exception for permanent job failures (such as invalid payloads or
 * business-rule violations) that must not be retried automatically.
 */
public class NonRetryableJobException extends RuntimeException {

    public NonRetryableJobException(String message) {
        super(message);
    }

    public NonRetryableJobException(String message, Throwable cause) {
        super(message, cause);
    }
}
