package com.taskmesh.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Computes SHA-256 hex digests for API keys so raw secrets are never persisted in PostgreSQL.
 */
public final class ApiKeyHashUtil {

    private ApiKeyHashUtil() {
    }

    public static String sha256Hex(String rawKey) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(rawKey.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
