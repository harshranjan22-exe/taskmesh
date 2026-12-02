package com.taskmesh.job.domain;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Central state transition rules for jobs.
 * Keeping transitions in one explicit table makes lifecycle rules easy to read,
 * audit, and test without scattering if/else checks across services.
 */
public final class JobStateMachine {

    private static final Map<JobStatus, Set<JobStatus>> ALLOWED_TRANSITIONS = new EnumMap<>(JobStatus.class);

    static {
        ALLOWED_TRANSITIONS.put(JobStatus.CREATED, EnumSet.of(JobStatus.QUEUED, JobStatus.CANCELLED));
        ALLOWED_TRANSITIONS.put(JobStatus.QUEUED, EnumSet.of(JobStatus.PROCESSING, JobStatus.CANCELLED));
        ALLOWED_TRANSITIONS.put(JobStatus.PROCESSING, EnumSet.of(
                JobStatus.COMPLETED, JobStatus.RETRY_WAIT, JobStatus.FAILED, JobStatus.DEAD,
                JobStatus.CANCELLED, JobStatus.QUEUED
        ));
        ALLOWED_TRANSITIONS.put(JobStatus.RETRY_WAIT, EnumSet.of(JobStatus.QUEUED, JobStatus.CANCELLED));
        ALLOWED_TRANSITIONS.put(JobStatus.FAILED, EnumSet.of(JobStatus.QUEUED, JobStatus.CANCELLED));
        ALLOWED_TRANSITIONS.put(JobStatus.DEAD, EnumSet.of(JobStatus.QUEUED));
        ALLOWED_TRANSITIONS.put(JobStatus.COMPLETED, EnumSet.noneOf(JobStatus.class));
        ALLOWED_TRANSITIONS.put(JobStatus.CANCELLED, EnumSet.noneOf(JobStatus.class));
    }

    private JobStateMachine() {
    }

    public static boolean canTransition(JobStatus from, JobStatus to) {
        if (from == null || to == null) {
            return false;
        }
        return ALLOWED_TRANSITIONS.getOrDefault(from, EnumSet.noneOf(JobStatus.class)).contains(to);
    }

    public static boolean isEligibleForManualRetry(JobStatus status) {
        return status == JobStatus.FAILED || status == JobStatus.DEAD;
    }

    public static boolean isCancellable(JobStatus status) {
        return status == JobStatus.CREATED
                || status == JobStatus.QUEUED
                || status == JobStatus.RETRY_WAIT
                || status == JobStatus.FAILED;
    }
}
