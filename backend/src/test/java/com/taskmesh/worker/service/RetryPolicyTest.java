package com.taskmesh.worker.service;

import com.taskmesh.common.config.TaskMeshProperties;
import com.taskmesh.worker.handler.NonRetryableJobException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

class RetryPolicyTest {

    private RetryPolicy retryPolicy;

    @BeforeEach
    void setUp() {
        TaskMeshProperties properties = new TaskMeshProperties();
        properties.getRetry().setInitialDelayMs(5000);
        properties.getRetry().setMultiplier(2.0);
        properties.getRetry().setMaxDelayMs(25_000);
        retryPolicy = new RetryPolicy(properties);
    }

    @Test
    void distinguishesRetryableFromNonRetryableErrors() {
        assertThat(retryPolicy.isRetryable(new IllegalStateException("transient"))).isTrue();
        assertThat(retryPolicy.isRetryable(new TimeoutException("timed out"))).isTrue();
        assertThat(retryPolicy.isRetryable(new NonRetryableJobException("bad input"))).isFalse();
        assertThat(retryPolicy.isRetryable(new IllegalArgumentException("invalid arg"))).isFalse();
        assertThat(retryPolicy.isRetryable(new RuntimeException("wrapper", new NonRetryableJobException("inner"))))
                .isFalse();
    }

    @Test
    void calculatesExponentialBackoffCappedAtMaxDelay() {
        assertThat(retryPolicy.calculateBackoff(1)).isEqualTo(Duration.ofSeconds(5));
        assertThat(retryPolicy.calculateBackoff(2)).isEqualTo(Duration.ofSeconds(10));
        assertThat(retryPolicy.calculateBackoff(3)).isEqualTo(Duration.ofSeconds(20));
        assertThat(retryPolicy.calculateBackoff(4)).isEqualTo(Duration.ofSeconds(25));

        Instant now = Instant.parse("2026-12-02T10:00:00Z");
        assertThat(retryPolicy.calculateNextRetryAt(2, now)).isEqualTo(Instant.parse("2026-12-02T10:00:10Z"));
    }

    @Test
    void respectsMaxAttemptsAndRetryability() {
        assertThat(retryPolicy.shouldRetry(1, 3, new IllegalStateException("transient"))).isTrue();
        assertThat(retryPolicy.shouldRetry(2, 3, new IllegalStateException("transient"))).isTrue();
        assertThat(retryPolicy.shouldRetry(3, 3, new IllegalStateException("transient"))).isFalse();
        assertThat(retryPolicy.shouldRetry(1, 3, new NonRetryableJobException("permanent"))).isFalse();
    }
}
