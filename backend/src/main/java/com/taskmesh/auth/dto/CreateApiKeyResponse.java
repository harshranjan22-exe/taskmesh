package com.taskmesh.auth.dto;

/**
 * Returned only once upon API key creation so the caller can copy the raw secret.
 */
public record CreateApiKeyResponse(
        ApiKeyResponse apiKey,
        String rawKey
) {
}
