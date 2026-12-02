package com.taskmesh.worker.service;

import com.taskmesh.common.config.TaskMeshProperties;
import com.taskmesh.worker.handler.NonRetryableJobException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Encapsulates retry eligibility and exponential backoff delay calculations.
 */
@Component
public class RetryPolicy {

    private final TaskMeshProperties properties;

    public RetryPolicy(TaskMeshProperties properties) {
        this.properties = properties;
    }

    public boolean isRetryable(Throwable error) {
        Throwable cursor = error;
        while (cursor != null) {
            if (cursor instanceof NonRetryableJobException || cursor instanceof IllegalArgumentException) {
                return false;
            }
            cursor = cursor.getCause();
        }
        return true;
    }

    public boolean shouldRetry(int attemptCount, int maxAttempts, Throwable error) {
        return attemptCount < maxAttempts && isRetryable(error);
    }

    public Duration calculateBackoff(int attemptCount) {
        TaskMeshProperties.Retry retry = properties.getRetry();
        long initialDelayMs = Math.max(0L, retry.getInitialDelayMs());
        long maxDelayMs = Math.max(initialDelayMs, retry.getMaxDelayMs());
        double multiplier = Math.max(1.0, retry.getMultiplier());

        int exponent = Math.max(0, attemptCount - 1);
        double scaled = initialDelayMs * Math.pow(multiplier, exponent);
        long delayMs = Double.isFinite(scaled) ? Math.min(maxDelayMs, Math.round(scaled)) : maxDelayMs;
        return Duration.ofMillis(delayMs);
    }

    public Instant calculateNextRetryAt(int attemptCount, Instant failureTime) {
        return failureTime.plus(calculateBackoff(attemptCount));
    }
}
