package com.taskmesh.worker.service;

import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Tracks active in-flight executions and buffered processed/failed counts
 * for periodic reporting by WorkerHeartbeatService.
 */
@Component
public class WorkerMetricsTracker {

    private final AtomicInteger activeJobs = new AtomicInteger(0);
    private final AtomicLong processedDelta = new AtomicLong(0);
    private final AtomicLong failedDelta = new AtomicLong(0);

    public void onJobStarted() {
        activeJobs.incrementAndGet();
    }

    public void onJobSucceeded() {
        activeJobs.updateAndGet(current -> Math.max(0, current - 1));
        processedDelta.incrementAndGet();
    }

    public void onJobFailed() {
        activeJobs.updateAndGet(current -> Math.max(0, current - 1));
        failedDelta.incrementAndGet();
    }

    public int getActiveJobs() {
        return activeJobs.get();
    }

    public long drainProcessedDelta() {
        return processedDelta.getAndSet(0);
    }

    public long drainFailedDelta() {
        return failedDelta.getAndSet(0);
    }
}
