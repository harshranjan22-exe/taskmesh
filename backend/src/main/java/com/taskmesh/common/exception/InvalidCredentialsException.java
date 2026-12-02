package com.taskmesh.common.exception;

/**
 * Thrown when login credentials are invalid or the account is disabled.
 */
public class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException(String message) {
        super(message);
    }
}
