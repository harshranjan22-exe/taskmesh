package com.taskmesh.idempotency.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobType;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Produces a deterministic SHA-256 fingerprint of a job creation request
 * (independent of JSON map key ordering) for idempotency conflict detection.
 */
@Component
public class RequestHashCalculator {

    private final ObjectMapper canonicalMapper;

    public RequestHashCalculator(ObjectMapper objectMapper) {
        this.canonicalMapper = objectMapper.copy()
                .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    }

    public String hashCreateJobRequest(
            JobType type,
            JobPriority priority,
            int maxAttempts,
            Map<String, Object> payload
    ) {
        try {
            Map<String, Object> canonical = new LinkedHashMap<>();
            canonical.put("maxAttempts", maxAttempts);
            canonical.put("payload", payload);
            canonical.put("priority", priority.name());
            canonical.put("type", type.name());

            byte[] serialized = canonicalMapper.writeValueAsBytes(canonical);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(serialized);
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to hash job submission request", ex);
        }
    }
}
