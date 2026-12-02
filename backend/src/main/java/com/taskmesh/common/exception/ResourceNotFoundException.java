package com.taskmesh.common.exception;

/**
 * Thrown when a requested entity (such as a job) does not exist.
 */
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}
