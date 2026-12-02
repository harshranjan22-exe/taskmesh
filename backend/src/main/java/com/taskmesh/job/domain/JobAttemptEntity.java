package com.taskmesh.job.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Records a single worker execution attempt for a job.
 */
@Entity
@Table(name = "job_attempts")
public class JobAttemptEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "job_id", nullable = false, updatable = false)
    private JobEntity job;

    @Column(name = "attempt_number", nullable = false, updatable = false)
    private int attemptNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private JobAttemptStatus status;

    @Column(name = "worker_id", length = 100)
    private String workerId;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "error_code", length = 100)
    private String errorCode;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "output", columnDefinition = "jsonb")
    private Map<String, Object> output;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected JobAttemptEntity() {
    }

    public JobAttemptEntity(
            UUID id,
            JobEntity job,
            int attemptNumber,
            JobAttemptStatus status,
            String workerId,
            Instant startedAt
    ) {
        this.id = id;
        this.job = job;
        this.attemptNumber = attemptNumber;
        this.status = status;
        this.workerId = workerId;
        this.startedAt = startedAt;
        this.createdAt = startedAt;
    }

    public UUID getId() {
        return id;
    }

    public JobEntity getJob() {
        return job;
    }

    public int getAttemptNumber() {
        return attemptNumber;
    }

    public JobAttemptStatus getStatus() {
        return status;
    }

    public String getWorkerId() {
        return workerId;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public Long getDurationMs() {
        return durationMs;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public Map<String, Object> getOutput() {
        return output;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void markSucceeded(Map<String, Object> output, Instant finishedAt) {
        this.status = JobAttemptStatus.SUCCEEDED;
        this.output = output;
        this.finishedAt = finishedAt;
        this.durationMs = Math.max(0L, Duration.between(this.startedAt, finishedAt).toMillis());
    }

    public void markFailed(JobAttemptStatus failureStatus, String errorCode, String errorMessage, Instant finishedAt) {
        this.status = failureStatus;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
        this.finishedAt = finishedAt;
        this.durationMs = Math.max(0L, Duration.between(this.startedAt, finishedAt).toMillis());
    }
}
