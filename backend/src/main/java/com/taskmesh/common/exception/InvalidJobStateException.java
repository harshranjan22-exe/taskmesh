package com.taskmesh.common.exception;

/**
 * Thrown when an operation (such as retry or cancel) is not permitted in the job's current state.
 */
public class InvalidJobStateException extends RuntimeException {

    public InvalidJobStateException(String message) {
        super(message);
    }
}
