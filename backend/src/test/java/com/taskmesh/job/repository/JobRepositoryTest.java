package com.taskmesh.job.repository;

import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobStatus;
import com.taskmesh.job.domain.JobType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class JobRepositoryTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private JobRepository jobRepository;

    @Test
    void claimsDueRetryJobsAndExpiredLeasesAndConditionallyTransitions() {
        Instant now = Instant.parse("2026-12-02T12:00:00Z");

        JobEntity dueRetry = new JobEntity(
                UUID.randomUUID(), JobType.TEXT_PROCESSING, JobStatus.CREATED, JobPriority.HIGH,
                Map.of("text", "retry me"), 3, now.minusSeconds(60)
        );
        dueRetry.scheduleRetry("transient", now.minusSeconds(5), now.minusSeconds(30));

        JobEntity futureRetry = new JobEntity(
                UUID.randomUUID(), JobType.TEXT_PROCESSING, JobStatus.CREATED, JobPriority.LOW,
                Map.of("text", "wait"), 3, now.minusSeconds(60)
        );
        futureRetry.scheduleRetry("transient", now.plusSeconds(60), now.minusSeconds(30));

        JobEntity expiredLease = new JobEntity(
                UUID.randomUUID(), JobType.REPORT_GENERATION, JobStatus.CREATED, JobPriority.MEDIUM,
                Map.of("title", "stale"), 3, now.minusSeconds(120)
        );
        expiredLease.markQueued(now.minusSeconds(90));
        expiredLease.startProcessing("worker-dead", now.minusSeconds(80), now.minusSeconds(10));

        jobRepository.saveAllAndFlush(List.of(dueRetry, futureRetry, expiredLease));

        List<JobEntity> dueRetries = jobRepository.claimDueRetryJobs(now, 10);
        assertThat(dueRetries).extracting(JobEntity::getId).containsExactly(dueRetry.getId());

        List<JobEntity> expiredLeases = jobRepository.claimExpiredLeaseJobs(now, 10);
        assertThat(expiredLeases).extracting(JobEntity::getId).containsExactly(expiredLease.getId());

        JobEntity createdJob = jobRepository.saveAndFlush(new JobEntity(
                UUID.randomUUID(), JobType.TEXT_PROCESSING, JobStatus.CREATED, JobPriority.MEDIUM,
                Map.of("text", "conditional"), 3, now
        ));
        assertThat(jobRepository.transitionStatusIfExpected(
                createdJob.getId(), JobStatus.CREATED, JobStatus.QUEUED, now.plusSeconds(1))).isEqualTo(1);
        assertThat(jobRepository.transitionStatusIfExpected(
                createdJob.getId(), JobStatus.CREATED, JobStatus.QUEUED, now.plusSeconds(2))).isZero();
    }
}
