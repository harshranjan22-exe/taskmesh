package com.taskmesh.common.exception;

import java.time.Instant;
import java.util.Map;

/**
 * Consistent JSON error payload returned across all REST endpoints.
 */
public record ApiErrorResponse(
        Instant timestamp,
        int status,
        String error,
        String message,
        String path,
        Map<String, String> fieldErrors
) {
}
