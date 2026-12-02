package com.taskmesh.job.service;

import com.taskmesh.common.config.TaskMeshProperties;
import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobEventEntity;
import com.taskmesh.job.domain.JobStateMachine;
import com.taskmesh.job.domain.JobStatus;
import com.taskmesh.job.repository.JobEventRepository;
import com.taskmesh.job.repository.JobRepository;
import com.taskmesh.outbox.service.OutboxService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Polls jobs waiting in RETRY_WAIT whose backoff delay has elapsed,
 * transitions them to QUEUED, and writes outbox dispatch events atomically.
 */
@Component
@ConditionalOnProperty(name = "taskmesh.retry.enabled", havingValue = "true")
public class RetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(RetryScheduler.class);

    private final JobRepository jobRepository;
    private final JobEventRepository jobEventRepository;
    private final OutboxService outboxService;
    private final TaskMeshProperties properties;
    private final Clock clock;

    public RetryScheduler(
            JobRepository jobRepository,
            JobEventRepository jobEventRepository,
            OutboxService outboxService,
            TaskMeshProperties properties,
            Clock clock
    ) {
        this.jobRepository = jobRepository;
        this.jobEventRepository = jobEventRepository;
        this.outboxService = outboxService;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${taskmesh.retry.poll-interval-ms:1000}")
    @Transactional
    public int requeueDueRetries() {
        Instant now = clock.instant();
        List<JobEntity> dueJobs = jobRepository.claimDueRetryJobs(now, properties.getRetry().getBatchSize());
        int requeued = 0;

        for (JobEntity job : dueJobs) {
            if (!JobStateMachine.canTransition(job.getStatus(), JobStatus.QUEUED)) {
                continue;
            }
            JobStatus previousStatus = job.getStatus();
            job.requeueFromRetryWait(now);
            jobRepository.save(job);

            jobEventRepository.save(new JobEventEntity(
                    UUID.randomUUID(),
                    job,
                    previousStatus,
                    JobStatus.QUEUED,
                    "JOB_REQUEUED",
                    "Backoff elapsed; re-queued for attempt #" + (job.getAttemptCount() + 1),
                    now
            ));
            outboxService.enqueueJobDispatch(job);
            requeued++;
            log.info("Re-queued job {} from RETRY_WAIT for next attempt", job.getId());
        }

        return requeued;
    }
}
