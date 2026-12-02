package com.taskmesh.scheduler.service;

import com.taskmesh.common.config.TaskMeshProperties;
import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobEventEntity;
import com.taskmesh.job.domain.JobStatus;
import com.taskmesh.job.repository.JobEventRepository;
import com.taskmesh.job.repository.JobRepository;
import com.taskmesh.outbox.service.OutboxService;
import com.taskmesh.scheduler.domain.ScheduledJobEntity;
import com.taskmesh.scheduler.repository.ScheduledJobRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Polls due one-time scheduled jobs, atomically creates concrete JobEntity +
 * OutboxEventEntity records, and marks the scheduled entry TRIGGERED.
 */
@Service
@ConditionalOnProperty(name = "taskmesh.scheduler.enabled", havingValue = "true")
public class ScheduledJobPoller {

    private static final Logger log = LoggerFactory.getLogger(ScheduledJobPoller.class);

    private final ScheduledJobRepository scheduledJobRepository;
    private final JobRepository jobRepository;
    private final JobEventRepository jobEventRepository;
    private final OutboxService outboxService;
    private final TaskMeshProperties properties;
    private final Clock clock;

    public ScheduledJobPoller(
            ScheduledJobRepository scheduledJobRepository,
            JobRepository jobRepository,
            JobEventRepository jobEventRepository,
            OutboxService outboxService,
            TaskMeshProperties properties,
            Clock clock
    ) {
        this.scheduledJobRepository = scheduledJobRepository;
        this.jobRepository = jobRepository;
        this.jobEventRepository = jobEventRepository;
        this.outboxService = outboxService;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${taskmesh.scheduler.poll-interval-ms:1000}")
    @Transactional
    public int triggerDueJobs() {
        Instant now = clock.instant();
        List<ScheduledJobEntity> due = scheduledJobRepository.claimDueScheduledJobs(
                now,
                properties.getScheduler().getBatchSize()
        );
        int triggeredCount = 0;

        for (ScheduledJobEntity scheduled : due) {
            JobEntity job = new JobEntity(
                    UUID.randomUUID(),
                    scheduled.getJobType(),
                    JobStatus.CREATED,
                    scheduled.getPriority(),
                    scheduled.getPayload(),
                    scheduled.getMaxAttempts(),
                    null,
                    scheduled.getUserId(),
                    now
            );
            JobEntity savedJob = jobRepository.save(job);
            jobEventRepository.save(new JobEventEntity(
                    UUID.randomUUID(),
                    savedJob,
                    null,
                    JobStatus.CREATED,
                    "JOB_CREATED",
                    "Triggered from scheduled job " + scheduled.getId(),
                    now
            ));
            outboxService.enqueueJobDispatch(savedJob);

            if (scheduled.getCronExpression() != null && !scheduled.getCronExpression().isBlank()) {
                CronExpression cron = CronExpression.parse(scheduled.getCronExpression());
                ZonedDateTime nextZdt = cron.next(ZonedDateTime.ofInstant(now, ZoneOffset.UTC));
                Instant nextRun = nextZdt != null ? nextZdt.toInstant() : now.plusSeconds(60);
                scheduled.advanceNextCronRun(savedJob.getId(), nextRun, now);
            } else {
                scheduled.markTriggered(savedJob.getId(), now);
            }
            scheduledJobRepository.save(scheduled);
            triggeredCount++;
            log.info("Triggered scheduled job {} -> created job {}", scheduled.getId(), savedJob.getId());
        }

        return triggeredCount;
    }
}
