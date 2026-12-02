package com.taskmesh.worker.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Tracks a live or historical TaskMesh worker process and its latest heartbeat.
 */
@Entity
@Table(name = "workers")
public class WorkerEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false, length = 100)
    private String id;

    @Column(name = "hostname", nullable = false, length = 150)
    private String hostname;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private WorkerStatus status;

    @Column(name = "concurrency", nullable = false)
    private int concurrency;

    @Column(name = "active_jobs", nullable = false)
    private int activeJobs;

    @Column(name = "processed_count", nullable = false)
    private long processedCount;

    @Column(name = "failed_count", nullable = false)
    private long failedCount;

    @Column(name = "last_heartbeat_at", nullable = false)
    private Instant lastHeartbeatAt;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "stopped_at")
    private Instant stoppedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected WorkerEntity() {
    }

    public WorkerEntity(String id, String hostname, int concurrency, Instant now) {
        this.id = id;
        this.hostname = hostname;
        this.status = WorkerStatus.UP;
        this.concurrency = concurrency;
        this.activeJobs = 0;
        this.processedCount = 0;
        this.failedCount = 0;
        this.lastHeartbeatAt = now;
        this.startedAt = now;
        this.updatedAt = now;
    }

    public String getId() {
        return id;
    }

    public String getHostname() {
        return hostname;
    }

    public WorkerStatus getStatus() {
        return status;
    }

    public int getConcurrency() {
        return concurrency;
    }

    public int getActiveJobs() {
        return activeJobs;
    }

    public long getProcessedCount() {
        return processedCount;
    }

    public long getFailedCount() {
        return failedCount;
    }

    public Instant getLastHeartbeatAt() {
        return lastHeartbeatAt;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getStoppedAt() {
        return stoppedAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void recordHeartbeat(int activeJobs, long processedDelta, long failedDelta, Instant now) {
        this.status = WorkerStatus.UP;
        this.activeJobs = activeJobs;
        this.processedCount = this.processedCount + processedDelta;
        this.failedCount = this.failedCount + failedDelta;
        this.lastHeartbeatAt = now;
        this.stoppedAt = null;
        this.updatedAt = now;
    }

    public void markStale(Instant now) {
        this.status = WorkerStatus.STALE;
        this.updatedAt = now;
    }

    public void markStopped(long processedDelta, long failedDelta, Instant now) {
        this.status = WorkerStatus.STOPPED;
        this.activeJobs = 0;
        this.processedCount = this.processedCount + processedDelta;
        this.failedCount = this.failedCount + failedDelta;
        this.stoppedAt = now;
        this.updatedAt = now;
    }
}
