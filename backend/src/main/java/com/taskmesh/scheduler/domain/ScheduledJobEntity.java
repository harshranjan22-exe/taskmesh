package com.taskmesh.scheduler.domain;

import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobType;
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
 * Represents a one-time job scheduled for future execution at a configured timestamp.
 */
@Entity
@Table(name = "scheduled_jobs")
public class ScheduledJobEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "job_type", nullable = false, length = 50)
    private JobType jobType;

    @Enumerated(EnumType.STRING)
    @Column(name = "priority", nullable = false, length = 20)
    private JobPriority priority;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> payload;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts;

    @Column(name = "scheduled_for", nullable = false)
    private Instant scheduledFor;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ScheduledJobStatus status;

    @Column(name = "triggered_job_id")
    private UUID triggeredJobId;

    @Column(name = "cron_expression", length = 100)
    private String cronExpression;

    @Column(name = "run_count", nullable = false)
    private long runCount;

    @Column(name = "last_triggered_at")
    private Instant lastTriggeredAt;

    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "triggered_at")
    private Instant triggeredAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    protected ScheduledJobEntity() {
    }

    public ScheduledJobEntity(
            UUID id,
            JobType jobType,
            JobPriority priority,
            Map<String, Object> payload,
            int maxAttempts,
            Instant scheduledFor,
            Instant now
    ) {
        this(id, jobType, priority, payload, maxAttempts, scheduledFor, null, now);
    }

    public ScheduledJobEntity(
            UUID id,
            JobType jobType,
            JobPriority priority,
            Map<String, Object> payload,
            int maxAttempts,
            Instant scheduledFor,
            UUID userId,
            Instant now
    ) {
        this(id, jobType, priority, payload, maxAttempts, scheduledFor, null, userId, now);
    }

    public ScheduledJobEntity(
            UUID id,
            JobType jobType,
            JobPriority priority,
            Map<String, Object> payload,
            int maxAttempts,
            Instant scheduledFor,
            String cronExpression,
            UUID userId,
            Instant now
    ) {
        this.id = id;
        this.jobType = jobType;
        this.priority = priority;
        this.payload = payload;
        this.maxAttempts = maxAttempts;
        this.scheduledFor = scheduledFor;
        this.cronExpression = cronExpression;
        this.runCount = 0L;
        this.status = ScheduledJobStatus.SCHEDULED;
        this.userId = userId;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public JobType getJobType() {
        return jobType;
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

    public Instant getScheduledFor() {
        return scheduledFor;
    }

    public ScheduledJobStatus getStatus() {
        return status;
    }

    public UUID getTriggeredJobId() {
        return triggeredJobId;
    }

    public String getCronExpression() {
        return cronExpression;
    }

    public long getRunCount() {
        return runCount;
    }

    public Instant getLastTriggeredAt() {
        return lastTriggeredAt;
    }

    public UUID getUserId() {
        return userId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getTriggeredAt() {
        return triggeredAt;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public void markTriggered(UUID jobId, Instant now) {
        this.status = ScheduledJobStatus.TRIGGERED;
        this.triggeredJobId = jobId;
        this.runCount += 1;
        this.lastTriggeredAt = now;
        this.triggeredAt = now;
        this.updatedAt = now;
    }

    public void advanceNextCronRun(UUID jobId, Instant nextScheduledFor, Instant now) {
        this.status = ScheduledJobStatus.SCHEDULED;
        this.triggeredJobId = jobId;
        this.runCount += 1;
        this.lastTriggeredAt = now;
        this.triggeredAt = now;
        this.scheduledFor = nextScheduledFor;
        this.updatedAt = now;
    }

    public void markCancelled(Instant now) {
        this.status = ScheduledJobStatus.CANCELLED;
        this.cancelledAt = now;
        this.updatedAt = now;
    }
}
