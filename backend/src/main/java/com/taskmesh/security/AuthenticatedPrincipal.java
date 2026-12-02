package com.taskmesh.security;

import com.taskmesh.auth.domain.UserRole;

import java.util.UUID;

/**
 * Immutable authenticated identity stored inside Spring Security's SecurityContext.
 */
public record AuthenticatedPrincipal(
        UUID userId,
        String email,
        UserRole role
) {
    public boolean isAdmin() {
        return role == UserRole.ADMIN;
    }
}
