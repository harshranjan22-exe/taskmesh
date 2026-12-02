package com.taskmesh.worker.service;

import com.taskmesh.common.config.TaskMeshProperties;
import com.taskmesh.job.domain.JobAttemptEntity;
import com.taskmesh.job.domain.JobAttemptStatus;
import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobEventEntity;
import com.taskmesh.job.domain.JobStateMachine;
import com.taskmesh.job.domain.JobStatus;
import com.taskmesh.job.repository.JobAttemptRepository;
import com.taskmesh.job.repository.JobEventRepository;
import com.taskmesh.job.repository.JobRepository;
import com.taskmesh.messaging.JobDispatchMessage;
import com.taskmesh.messaging.RabbitMqConfig;
import com.taskmesh.outbox.service.OutboxService;
import com.taskmesh.worker.domain.WorkerEntity;
import com.taskmesh.worker.domain.WorkerStatus;
import com.taskmesh.worker.repository.WorkerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Periodically detects stale worker heartbeats and recovers interrupted
 * PROCESSING jobs whose leases have expired without allowing duplicate execution.
 */
@Service
@ConditionalOnProperty(name = "taskmesh.lease-recovery.enabled", havingValue = "true")
public class LeaseRecoveryScheduler {

    private static final Logger log = LoggerFactory.getLogger(LeaseRecoveryScheduler.class);

    private final WorkerRepository workerRepository;
    private final JobRepository jobRepository;
    private final JobAttemptRepository jobAttemptRepository;
    private final JobEventRepository jobEventRepository;
    private final OutboxService outboxService;
    private final RabbitTemplate rabbitTemplate;
    private final TaskMeshProperties properties;
    private final Clock clock;

    public LeaseRecoveryScheduler(
            WorkerRepository workerRepository,
            JobRepository jobRepository,
            JobAttemptRepository jobAttemptRepository,
            JobEventRepository jobEventRepository,
            OutboxService outboxService,
            RabbitTemplate rabbitTemplate,
            TaskMeshProperties properties,
            Clock clock
    ) {
        this.workerRepository = workerRepository;
        this.jobRepository = jobRepository;
        this.jobAttemptRepository = jobAttemptRepository;
        this.jobEventRepository = jobEventRepository;
        this.outboxService = outboxService;
        this.rabbitTemplate = rabbitTemplate;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${taskmesh.lease-recovery.poll-interval-ms:5000}")
    @Transactional
    public int recoverStaleWorkersAndLeases() {
        Instant now = clock.instant();
        markStaleWorkers(now);
        return recoverExpiredJobLeases(now);
    }

    private void markStaleWorkers(Instant now) {
        Instant cutoff = now.minusSeconds(properties.getWorker().getStaleThresholdSeconds());
        List<WorkerEntity> staleWorkers = workerRepository.findByStatusAndLastHeartbeatAtBefore(WorkerStatus.UP, cutoff);
        for (WorkerEntity worker : staleWorkers) {
            worker.markStale(now);
            workerRepository.save(worker);
            log.warn("Marked worker {} as STALE (lastHeartbeatAt={})", worker.getId(), worker.getLastHeartbeatAt());
        }
    }

    private int recoverExpiredJobLeases(Instant now) {
        List<JobEntity> expiredJobs = jobRepository.claimExpiredLeaseJobs(
                now,
                properties.getLeaseRecovery().getBatchSize()
        );
        int recovered = 0;

        for (JobEntity job : expiredJobs) {
            String previousOwner = job.getLeaseOwner();
            closeRunningAttempts(job.getId(), now);

            if (job.getAttemptCount() < job.getMaxAttempts()
                    && JobStateMachine.canTransition(JobStatus.PROCESSING, JobStatus.QUEUED)) {
                job.recoverExpiredLeaseToQueued(now);
                jobRepository.save(job);
                jobEventRepository.save(new JobEventEntity(
                        UUID.randomUUID(),
                        job,
                        JobStatus.PROCESSING,
                        JobStatus.QUEUED,
                        "JOB_LEASE_RECOVERED",
                        "Recovered expired lease from worker " + previousOwner + "; re-queued",
                        now
                ));
                outboxService.enqueueJobDispatch(job);
                log.warn("Recovered stale job {} from worker {} and re-queued", job.getId(), previousOwner);
            } else if (JobStateMachine.canTransition(JobStatus.PROCESSING, JobStatus.DEAD)) {
                String error = "Worker lease expired (" + previousOwner + ") and max attempts exhausted";
                job.markDead(error, now);
                jobRepository.save(job);
                jobEventRepository.save(new JobEventEntity(
                        UUID.randomUUID(),
                        job,
                        JobStatus.PROCESSING,
                        JobStatus.DEAD,
                        "JOB_DEAD",
                        error,
                        now
                ));
                publishToDeadLetterQueue(job);
                log.warn("Marked stale job {} DEAD after lease expiration (attempts={}/{})",
                        job.getId(), job.getAttemptCount(), job.getMaxAttempts());
            }
            recovered++;
        }

        return recovered;
    }

    private void closeRunningAttempts(UUID jobId, Instant now) {
        List<JobAttemptEntity> runningAttempts = jobAttemptRepository.findByJobIdAndStatus(jobId, JobAttemptStatus.RUNNING);
        for (JobAttemptEntity attempt : runningAttempts) {
            attempt.markFailed(
                    JobAttemptStatus.TIMED_OUT,
                    "WORKER_LEASE_EXPIRED",
                    "Worker lease expired before attempt completion",
                    now
            );
            jobAttemptRepository.save(attempt);
        }
    }

    private void publishToDeadLetterQueue(JobEntity job) {
        try {
            JobDispatchMessage message = new JobDispatchMessage(job.getId(), job.getType(), job.getPriority());
            rabbitTemplate.convertAndSend(
                    RabbitMqConfig.DLX_EXCHANGE,
                    RabbitMqConfig.DLQ_ROUTING_KEY,
                    message,
                    msg -> {
                        msg.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                        return msg;
                    }
            );
        } catch (Exception ex) {
            log.warn("Failed to forward lease-exhausted job {} to DLQ: {}", job.getId(), ex.getMessage());
        }
    }
}
