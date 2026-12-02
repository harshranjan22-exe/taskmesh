package com.taskmesh.common.exception;

/**
 * Thrown when attempting to create a resource (such as a user email) that already exists.
 */
public class DuplicateResourceException extends RuntimeException {

    public DuplicateResourceException(String message) {
        super(message);
    }
}
