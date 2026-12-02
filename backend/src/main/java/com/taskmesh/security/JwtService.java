package com.taskmesh.security;

import com.taskmesh.auth.domain.UserEntity;
import com.taskmesh.auth.domain.UserRole;
import com.taskmesh.common.config.TaskMeshProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * Issues and validates signed HMAC-SHA256 JSON Web Tokens (JWT).
 */
@Service
public class JwtService {

    private final SecretKey signingKey;
    private final long expirationSeconds;
    private final Clock clock;

    public JwtService(TaskMeshProperties properties, Clock clock) {
        this.signingKey = deriveSigningKey(properties.getSecurity().getJwtSecret());
        this.expirationSeconds = properties.getSecurity().getJwtExpirationSeconds();
        this.clock = clock;
    }

    public String generateToken(UserEntity user) {
        Instant now = clock.instant();
        Instant expiresAt = now.plusSeconds(expirationSeconds);

        return Jwts.builder()
                .subject(user.getId().toString())
                .claim("email", user.getEmail())
                .claim("role", user.getRole().name())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(signingKey)
                .compact();
    }

    public AuthenticatedPrincipal parseToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .clock(() -> Date.from(clock.instant()))
                .build()
                .parseSignedClaims(token)
                .getPayload();

        UUID userId = UUID.fromString(claims.getSubject());
        String email = claims.get("email", String.class);
        String roleName = claims.get("role", String.class);
        return new AuthenticatedPrincipal(userId, email, UserRole.valueOf(roleName));
    }

    public long getExpirationSeconds() {
        return expirationSeconds;
    }

    private SecretKey deriveSigningKey(String configuredSecret) {
        try {
            byte[] raw = configuredSecret.getBytes(StandardCharsets.UTF_8);
            if (raw.length < 32) {
                raw = MessageDigest.getInstance("SHA-256").digest(raw);
            }
            return Keys.hmacShaKeyFor(raw);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to initialize JWT signing key", ex);
        }
    }
}
