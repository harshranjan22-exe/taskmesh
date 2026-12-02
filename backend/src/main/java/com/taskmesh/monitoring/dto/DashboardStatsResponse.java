package com.taskmesh.monitoring.dto;

import com.taskmesh.job.dto.JobSummaryResponse;

import java.time.Instant;
import java.util.List;

/**
 * Aggregated system metrics displayed on the Overview Dashboard.
 */
public record DashboardStatsResponse(
        long totalJobs,
        long pendingJobs,
        long processingJobs,
        long completedJobs,
        long failedJobs,
        long deadJobs,
        long cancelledJobs,
        double averageExecutionTimeMs,
        long completedLastHour,
        double jobsPerMinute,
        long totalQueueDepth,
        long dlqDepth,
        long activeWorkers,
        long totalWorkers,
        List<JobSummaryResponse> recentJobs,
        Instant generatedAt
) {
}
