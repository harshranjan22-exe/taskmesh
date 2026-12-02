package com.taskmesh.auth.dto;

import com.taskmesh.auth.domain.ApiKeyEntity;

import java.time.Instant;
import java.util.UUID;

/**
 * Safe API key metadata view; never includes the key hash or raw secret.
 */
public record ApiKeyResponse(
        UUID id,
        String name,
        String keyPrefix,
        boolean revoked,
        Instant createdAt,
        Instant lastUsedAt,
        Instant revokedAt
) {
    public static ApiKeyResponse from(ApiKeyEntity entity) {
        return new ApiKeyResponse(
                entity.getId(),
                entity.getName(),
                entity.getKeyPrefix(),
                entity.isRevoked(),
                entity.getCreatedAt(),
                entity.getLastUsedAt(),
                entity.getRevokedAt()
        );
    }
}
