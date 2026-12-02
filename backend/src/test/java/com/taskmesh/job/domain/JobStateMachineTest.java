package com.taskmesh.job.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JobStateMachineTest {

    @Test
    void allowsExpectedLifecycleTransitions() {
        assertThat(JobStateMachine.canTransition(JobStatus.CREATED, JobStatus.QUEUED)).isTrue();
        assertThat(JobStateMachine.canTransition(JobStatus.CREATED, JobStatus.CANCELLED)).isTrue();
        assertThat(JobStateMachine.canTransition(JobStatus.QUEUED, JobStatus.PROCESSING)).isTrue();
        assertThat(JobStateMachine.canTransition(JobStatus.PROCESSING, JobStatus.COMPLETED)).isTrue();
        assertThat(JobStateMachine.canTransition(JobStatus.PROCESSING, JobStatus.RETRY_WAIT)).isTrue();
        assertThat(JobStateMachine.canTransition(JobStatus.PROCESSING, JobStatus.DEAD)).isTrue();
        assertThat(JobStateMachine.canTransition(JobStatus.FAILED, JobStatus.QUEUED)).isTrue();
        assertThat(JobStateMachine.canTransition(JobStatus.DEAD, JobStatus.QUEUED)).isTrue();
    }

    @Test
    void blocksTransitionsFromTerminalStates() {
        for (JobStatus target : JobStatus.values()) {
            assertThat(JobStateMachine.canTransition(JobStatus.COMPLETED, target)).isFalse();
            assertThat(JobStateMachine.canTransition(JobStatus.CANCELLED, target)).isFalse();
        }
        assertThat(JobStateMachine.canTransition(null, JobStatus.QUEUED)).isFalse();
        assertThat(JobStateMachine.canTransition(JobStatus.CREATED, null)).isFalse();
    }

    @Test
    void identifiesRetryAndCancelEligibilityCorrectly() {
        assertThat(JobStateMachine.isEligibleForManualRetry(JobStatus.FAILED)).isTrue();
        assertThat(JobStateMachine.isEligibleForManualRetry(JobStatus.DEAD)).isTrue();
        assertThat(JobStateMachine.isEligibleForManualRetry(JobStatus.COMPLETED)).isFalse();
        assertThat(JobStateMachine.isEligibleForManualRetry(JobStatus.CREATED)).isFalse();
        assertThat(JobStateMachine.isEligibleForManualRetry(JobStatus.PROCESSING)).isFalse();

        assertThat(JobStateMachine.isCancellable(JobStatus.CREATED)).isTrue();
        assertThat(JobStateMachine.isCancellable(JobStatus.QUEUED)).isTrue();
        assertThat(JobStateMachine.isCancellable(JobStatus.RETRY_WAIT)).isTrue();
        assertThat(JobStateMachine.isCancellable(JobStatus.FAILED)).isTrue();
        assertThat(JobStateMachine.isCancellable(JobStatus.COMPLETED)).isFalse();
        assertThat(JobStateMachine.isCancellable(JobStatus.CANCELLED)).isFalse();
        assertThat(JobStateMachine.isCancellable(JobStatus.PROCESSING)).isFalse();
    }
}
