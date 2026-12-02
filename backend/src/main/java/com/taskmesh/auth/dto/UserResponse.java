package com.taskmesh.auth.dto;

import com.taskmesh.auth.domain.UserEntity;
import com.taskmesh.auth.domain.UserRole;

import java.time.Instant;
import java.util.UUID;

/**
 * Public user representation; never exposes password hashes.
 */
public record UserResponse(
        UUID id,
        String email,
        String name,
        UserRole role,
        boolean enabled,
        Instant createdAt
) {
    public static UserResponse from(UserEntity user) {
        return new UserResponse(
                user.getId(),
                user.getEmail(),
                user.getName(),
                user.getRole(),
                user.isEnabled(),
                user.getCreatedAt()
        );
    }
}
