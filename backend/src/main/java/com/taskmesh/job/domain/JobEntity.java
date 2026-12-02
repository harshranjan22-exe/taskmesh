package com.taskmesh.job.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Persistent representation of a background job stored in PostgreSQL.
 */
@Entity
@Table(name = "jobs")
public class JobEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 50)
    private JobType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private JobStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "priority", nullable = false, length = 20)
    private JobPriority priority;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> payload;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "result", columnDefinition = "jsonb")
    private Map<String, Object> result;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    @Column(name = "lease_owner", length = 100)
    private String leaseOwner;

    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;

    @Column(name = "next_retry_at")
    private Instant nextRetryAt;

    @Column(name = "dead_at")
    private Instant deadAt;

    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "workflow_id")
    private UUID workflowId;

    @Column(name = "workflow_step_index")
    private Integer workflowStepIndex;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    protected JobEntity() {
    }

    public JobEntity(
            UUID id,
            JobType type,
            JobStatus status,
            JobPriority priority,
            Map<String, Object> payload,
            int maxAttempts,
            Instant now
    ) {
        this(id, type, status, priority, payload, maxAttempts, null, now);
    }

    public JobEntity(
            UUID id,
            JobType type,
            JobStatus status,
            JobPriority priority,
            Map<String, Object> payload,
            int maxAttempts,
            String idempotencyKey,
            Instant now
    ) {
        this(id, type, status, priority, payload, maxAttempts, idempotencyKey, null, now);
    }

    public JobEntity(
            UUID id,
            JobType type,
            JobStatus status,
            JobPriority priority,
            Map<String, Object> payload,
            int maxAttempts,
            String idempotencyKey,
            UUID userId,
            Instant now
    ) {
        this.id = id;
        this.type = type;
        this.status = status;
        this.priority = priority;
        this.payload = payload;
        this.maxAttempts = maxAttempts;
        this.attemptCount = 0;
        this.idempotencyKey = idempotencyKey;
        this.userId = userId;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public JobType getType() {
        return type;
    }

    public JobStatus getStatus() {
        return status;
    }

    public JobPriority getPriority() {
        return priority;
    }

    public Map<String, Object> getPayload() {
        return payload;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public int getAttemptCount() {
        return attemptCount;
    }

    public Map<String, Object> getResult() {
        return result;
    }

    public String getLastError() {
        return lastError;
    }

    public String getLeaseOwner() {
        return leaseOwner;
    }

    public Instant getLeaseExpiresAt() {
        return leaseExpiresAt;
    }

    public Instant getNextRetryAt() {
        return nextRetryAt;
    }

    public Instant getDeadAt() {
        return deadAt;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getWorkflowId() {
        return workflowId;
    }

    public Integer getWorkflowStepIndex() {
        return workflowStepIndex;
    }

    public void assignWorkflow(UUID workflowId, int workflowStepIndex) {
        this.workflowId = workflowId;
        this.workflowStepIndex = workflowStepIndex;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public void setStatus(JobStatus status, Instant now) {
        this.status = status;
        this.updatedAt = now;
        if (status == JobStatus.CANCELLED) {
            this.cancelledAt = now;
            this.nextRetryAt = null;
            this.leaseOwner = null;
            this.leaseExpiresAt = null;
        }
    }

    public void markQueued(Instant now) {
        this.status = JobStatus.QUEUED;
        this.updatedAt = now;
    }

    public int startProcessing(String workerId, Instant now, Instant leaseExpiresAt) {
        this.status = JobStatus.PROCESSING;
        this.attemptCount = this.attemptCount + 1;
        if (this.startedAt == null) {
            this.startedAt = now;
        }
        this.leaseOwner = workerId;
        this.leaseExpiresAt = leaseExpiresAt;
        this.nextRetryAt = null;
        this.updatedAt = now;
        return this.attemptCount;
    }

    public void markCompleted(Map<String, Object> result, Instant now) {
        this.status = JobStatus.COMPLETED;
        this.result = result;
        this.lastError = null;
        this.completedAt = now;
        this.nextRetryAt = null;
        this.leaseOwner = null;
        this.leaseExpiresAt = null;
        this.updatedAt = now;
    }

    public void scheduleRetry(String errorMessage, Instant nextRetryAt, Instant now) {
        this.status = JobStatus.RETRY_WAIT;
        this.lastError = errorMessage;
        this.nextRetryAt = nextRetryAt;
        this.leaseOwner = null;
        this.leaseExpiresAt = null;
        this.updatedAt = now;
    }

    public void requeueFromRetryWait(Instant now) {
        this.status = JobStatus.QUEUED;
        this.nextRetryAt = null;
        this.updatedAt = now;
    }

    public void recoverExpiredLeaseToQueued(Instant now) {
        this.status = JobStatus.QUEUED;
        this.leaseOwner = null;
        this.leaseExpiresAt = null;
        this.nextRetryAt = null;
        this.updatedAt = now;
    }

    public void markDead(String errorMessage, Instant now) {
        this.status = JobStatus.DEAD;
        this.lastError = errorMessage;
        this.deadAt = now;
        this.nextRetryAt = null;
        this.leaseOwner = null;
        this.leaseExpiresAt = null;
        this.updatedAt = now;
    }

    public void markFailed(String errorMessage, Instant now) {
        this.status = JobStatus.FAILED;
        this.lastError = errorMessage;
        this.leaseOwner = null;
        this.leaseExpiresAt = null;
        this.updatedAt = now;
    }

    public void resetForRetry(Instant now) {
        this.status = JobStatus.QUEUED;
        this.lastError = null;
        this.nextRetryAt = null;
        this.deadAt = null;
        this.leaseOwner = null;
        this.leaseExpiresAt = null;
        if (this.attemptCount >= this.maxAttempts) {
            this.maxAttempts = this.attemptCount + 1;
        }
        this.updatedAt = now;
    }
}
