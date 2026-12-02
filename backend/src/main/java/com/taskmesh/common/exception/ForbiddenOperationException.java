package com.taskmesh.common.exception;

/**
 * Thrown when an authenticated user attempts to access or modify another user's resource.
 */
public class ForbiddenOperationException extends RuntimeException {

    public ForbiddenOperationException(String message) {
        super(message);
    }
}
