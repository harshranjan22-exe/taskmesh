package com.taskmesh.workflow.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Durable multi-step workflow definition and execution state stored in PostgreSQL.
 */
@Entity
@Table(name = "workflows")
public class WorkflowEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private WorkflowStatus status;

    @Column(name = "total_steps", nullable = false)
    private int totalSteps;

    @Column(name = "current_step_index", nullable = false)
    private int currentStepIndex;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "steps", nullable = false, columnDefinition = "jsonb")
    private List<Map<String, Object>> steps;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "shared_context", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> sharedContext;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected WorkflowEntity() {
    }

    public WorkflowEntity(
            UUID id,
            UUID userId,
            String name,
            List<Map<String, Object>> steps,
            Map<String, Object> sharedContext,
            Instant now
    ) {
        this.id = id;
        this.userId = userId;
        this.name = name;
        this.status = WorkflowStatus.RUNNING;
        this.totalSteps = steps.size();
        this.currentStepIndex = 0;
        this.steps = steps;
        this.sharedContext = sharedContext;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getName() {
        return name;
    }

    public WorkflowStatus getStatus() {
        return status;
    }

    public int getTotalSteps() {
        return totalSteps;
    }

    public int getCurrentStepIndex() {
        return currentStepIndex;
    }

    public List<Map<String, Object>> getSteps() {
        return steps;
    }

    public Map<String, Object> getSharedContext() {
        return sharedContext;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void updateSharedContext(Map<String, Object> context, Instant now) {
        this.sharedContext = context;
        this.updatedAt = now;
    }

    public void advanceToStep(int nextStepIndex, Instant now) {
        this.currentStepIndex = nextStepIndex;
        this.updatedAt = now;
    }

    public void markCompleted(Instant now) {
        this.status = WorkflowStatus.COMPLETED;
        this.currentStepIndex = Math.max(0, totalSteps - 1);
        this.completedAt = now;
        this.updatedAt = now;
    }

    public void markFailed(String errorMessage, Instant now) {
        this.status = WorkflowStatus.FAILED;
        this.errorMessage = errorMessage;
        this.updatedAt = now;
    }
}
