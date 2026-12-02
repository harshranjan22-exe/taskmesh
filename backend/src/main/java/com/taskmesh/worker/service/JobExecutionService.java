package com.taskmesh.worker.service;

import com.taskmesh.common.config.TaskMeshProperties;
import com.taskmesh.job.domain.JobAttemptEntity;
import com.taskmesh.job.domain.JobAttemptStatus;
import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobEventEntity;
import com.taskmesh.job.domain.JobStateMachine;
import com.taskmesh.job.domain.JobStatus;
import com.taskmesh.job.domain.JobType;
import com.taskmesh.job.repository.JobAttemptRepository;
import com.taskmesh.job.repository.JobEventRepository;
import com.taskmesh.job.repository.JobRepository;
import com.taskmesh.monitoring.realtime.JobRealtimePublisher;
import com.taskmesh.outbox.service.OutboxService;
import com.taskmesh.worker.handler.JobHandler;
import com.taskmesh.worker.handler.JobHandlerRegistry;
import com.taskmesh.workflow.service.WorkflowService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Coordinates safe job claiming, lease fencing, bounded handler execution,
 * retry/dead-letter decisions, and durable outcome recording using short transactions.
 */
@Service
public class JobExecutionService implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(JobExecutionService.class);

    public enum ExecutionOutcome {
        COMPLETED,
        RETRY_WAIT,
        DEAD,
        IGNORED
    }

    private record ClaimedAttempt(JobEntity job, UUID attemptId) {
    }

    private final JobRepository jobRepository;
    private final JobAttemptRepository jobAttemptRepository;
    private final JobEventRepository jobEventRepository;
    private final JobHandlerRegistry handlerRegistry;
    private final RetryPolicy retryPolicy;
    private final WorkerMetricsTracker metricsTracker;
    private final TaskMeshProperties properties;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final ExecutorService executionExecutor;
    private OutboxService outboxService;
    private WorkflowService workflowService;
    private JobRealtimePublisher realtimePublisher;

    @Autowired(required = false)
    public void setOutboxService(OutboxService outboxService) {
        this.outboxService = outboxService;
    }

    @Autowired(required = false)
    public void setWorkflowService(WorkflowService workflowService) {
        this.workflowService = workflowService;
    }

    @Autowired(required = false)
    public void setRealtimePublisher(JobRealtimePublisher realtimePublisher) {
        this.realtimePublisher = realtimePublisher;
    }

    @Autowired
    public JobExecutionService(
            JobRepository jobRepository,
            JobAttemptRepository jobAttemptRepository,
            JobEventRepository jobEventRepository,
            JobHandlerRegistry handlerRegistry,
            RetryPolicy retryPolicy,
            WorkerMetricsTracker metricsTracker,
            TaskMeshProperties properties,
            PlatformTransactionManager transactionManager,
            Clock clock
    ) {
        this.jobRepository = jobRepository;
        this.jobAttemptRepository = jobAttemptRepository;
        this.jobEventRepository = jobEventRepository;
        this.handlerRegistry = handlerRegistry;
        this.retryPolicy = retryPolicy;
        this.metricsTracker = metricsTracker;
        this.properties = properties;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.executionExecutor = Executors.newVirtualThreadPerTaskExecutor();
    }

    public ExecutionOutcome processJob(UUID jobId, String workerId) {
        ClaimedAttempt claimed = claimJobForExecution(jobId, workerId);
        if (claimed == null) {
            return ExecutionOutcome.IGNORED;
        }
        publishRealtime(claimed.job(), "Started on " + workerId);

        metricsTracker.onJobStarted();
        try {
            Map<String, Object> result = executeWithTimeout(claimed.job());
            ExecutionOutcome outcome = recordSuccess(jobId, claimed.attemptId(), workerId, result);
            if (outcome == ExecutionOutcome.COMPLETED) {
                metricsTracker.onJobSucceeded();
                log.info("Job {} completed successfully on worker {}", jobId, workerId);
            } else {
                metricsTracker.onJobFailed();
            }
            return outcome;
        } catch (TimeoutException ex) {
            metricsTracker.onJobFailed();
            String message = "Job exceeded timeout of "
                    + properties.getWorker().getExecutionTimeoutSeconds() + "s";
            ExecutionOutcome outcome = recordFailure(
                    jobId, claimed.attemptId(), workerId, JobAttemptStatus.TIMED_OUT,
                    "EXECUTION_TIMEOUT", message, ex);
            log.warn("Job {} timed out on worker {} -> {}", jobId, workerId, outcome);
            return outcome;
        } catch (ExecutionException ex) {
            metricsTracker.onJobFailed();
            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
            ExecutionOutcome outcome = recordFailure(
                    jobId, claimed.attemptId(), workerId, JobAttemptStatus.FAILED,
                    cause.getClass().getSimpleName(), safeMessage(cause), cause);
            log.warn("Job {} failed on worker {} -> {}: {}", jobId, workerId, outcome, safeMessage(cause));
            return outcome;
        } catch (Exception ex) {
            metricsTracker.onJobFailed();
            ExecutionOutcome outcome = recordFailure(
                    jobId, claimed.attemptId(), workerId, JobAttemptStatus.FAILED,
                    ex.getClass().getSimpleName(), safeMessage(ex), ex);
            log.warn("Job {} failed on worker {} -> {}: {}", jobId, workerId, outcome, safeMessage(ex));
            return outcome;
        }
    }

    private ClaimedAttempt claimJobForExecution(UUID jobId, String workerId) {
        return transactionTemplate.execute(status -> {
            JobEntity job = jobRepository.findByIdForUpdate(jobId).orElse(null);
            if (job == null) {
                log.warn("Ignoring delivery for unknown job {}", jobId);
                return null;
            }

            JobStatus currentStatus = job.getStatus();
            if (currentStatus != JobStatus.QUEUED && currentStatus != JobStatus.CREATED) {
                log.info("Skipping duplicate or ineligible delivery for job {} in status {}", jobId, currentStatus);
                return null;
            }

            Instant now = clock.instant();
            Instant leaseExpiresAt = now.plusSeconds(properties.getWorker().getLeaseDurationSeconds());
            int attemptNumber = job.startProcessing(workerId, now, leaseExpiresAt);
            jobRepository.save(job);

            UUID attemptId = UUID.randomUUID();
            JobAttemptEntity attempt = new JobAttemptEntity(
                    attemptId,
                    job,
                    attemptNumber,
                    JobAttemptStatus.RUNNING,
                    workerId,
                    now
            );
            jobAttemptRepository.save(attempt);

            jobEventRepository.save(new JobEventEntity(
                    UUID.randomUUID(),
                    job,
                    currentStatus,
                    JobStatus.PROCESSING,
                    "JOB_STARTED",
                    "Execution attempt #" + attemptNumber + " started by " + workerId,
                    now
            ));

            return new ClaimedAttempt(job, attemptId);
        });
    }

    private Map<String, Object> executeWithTimeout(JobEntity job) throws Exception {
        JobHandler handler = handlerRegistry.getHandler(job.getType());
        long timeoutSeconds = properties.getWorker().getExecutionTimeoutSeconds();
        CompletableFuture<Map<String, Object>> future = CompletableFuture.supplyAsync(() -> {
            try {
                return handler.execute(job);
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        }, executionExecutor);

        try {
            return future.get(timeoutSeconds, TimeUnit.SECONDS);
        } catch (TimeoutException ex) {
            future.cancel(true);
            throw ex;
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof RuntimeException runtime && runtime.getCause() != null) {
                throw new ExecutionException(runtime.getCause());
            }
            throw ex;
        }
    }

    private ExecutionOutcome recordSuccess(UUID jobId, UUID attemptId, String workerId, Map<String, Object> result) {
        ExecutionOutcome outcome = transactionTemplate.execute(status -> {
            Instant finishedAt = clock.instant();
            JobEntity job = jobRepository.findByIdForUpdate(jobId).orElseThrow();
            JobAttemptEntity attempt = jobAttemptRepository.findById(attemptId).orElseThrow();

            if (!ownsActiveLease(job, workerId)) {
                log.warn("Worker {} lost lease for job {} before recording completion; ignoring result",
                        workerId, jobId);
                attempt.markFailed(JobAttemptStatus.FAILED, "LEASE_LOST",
                        "Lease expired or reclaimed before completion", finishedAt);
                jobAttemptRepository.save(attempt);
                return ExecutionOutcome.IGNORED;
            }

            Map<String, Object> finalResult = result;
            if (JobStateMachine.canTransition(job.getStatus(), JobStatus.COMPLETED)) {
                finalResult = maybeEnqueueReportWebhook(job, result, finishedAt);
                attempt.markSucceeded(finalResult, finishedAt);
                jobAttemptRepository.save(attempt);

                job.markCompleted(finalResult, finishedAt);
                jobRepository.save(job);
                jobEventRepository.save(new JobEventEntity(
                        UUID.randomUUID(),
                        job,
                        JobStatus.PROCESSING,
                        JobStatus.COMPLETED,
                        "JOB_COMPLETED",
                        "Completed on worker " + workerId,
                        finishedAt
                ));
                if (workflowService != null && job.getWorkflowId() != null) {
                    workflowService.advanceOnStepCompleted(job, finalResult, finishedAt);
                }
                publishRealtime(job, "Completed on " + workerId);
            } else {
                attempt.markSucceeded(finalResult, finishedAt);
                jobAttemptRepository.save(attempt);
            }
            return ExecutionOutcome.COMPLETED;
        });

        return outcome != null ? outcome : ExecutionOutcome.IGNORED;
    }

    private Map<String, Object> maybeEnqueueReportWebhook(
            JobEntity parentJob,
            Map<String, Object> result,
            Instant now
    ) {
        if (outboxService == null || parentJob.getType() != JobType.REPORT_GENERATION || result == null) {
            return result;
        }
        Object rawUrl = parentJob.getPayload().get("notifyWebhookUrl");
        if (!(rawUrl instanceof String notifyUrl) || notifyUrl.isBlank()) {
            return result;
        }

        UUID webhookJobId = UUID.randomUUID();
        Map<String, Object> webhookBody = new LinkedHashMap<>();
        webhookBody.put("event", "report.completed");
        webhookBody.put("parentJobId", parentJob.getId().toString());
        webhookBody.put("reportTitle", result.getOrDefault("reportTitle", "TaskMesh Report"));
        webhookBody.put("format", result.getOrDefault("format", "CSV"));
        webhookBody.put("metrics", result.getOrDefault("metrics", Map.of()));
        webhookBody.put("checksumSha256", result.getOrDefault("checksumSha256", ""));

        Map<String, Object> webhookPayload = new LinkedHashMap<>();
        webhookPayload.put("url", notifyUrl.trim());
        webhookPayload.put("method", "POST");
        webhookPayload.put("body", webhookBody);

        JobEntity webhookJob = new JobEntity(
                webhookJobId,
                JobType.WEBHOOK_DELIVERY,
                JobStatus.CREATED,
                parentJob.getPriority(),
                webhookPayload,
                3,
                null,
                parentJob.getUserId(),
                now
        );

        jobRepository.save(webhookJob);
        jobEventRepository.save(new JobEventEntity(
                UUID.randomUUID(),
                webhookJob,
                null,
                JobStatus.CREATED,
                "JOB_CREATED",
                "Chained report completion webhook for job " + parentJob.getId(),
                now
        ));
        outboxService.enqueueJobDispatch(webhookJob);

        Map<String, Object> updatedResult = new LinkedHashMap<>(result);
        updatedResult.put("notifyJobId", webhookJobId.toString());
        updatedResult.put("notifyWebhookUrl", notifyUrl.trim());
        log.info("Queued chained webhook job {} for completed report job {}", webhookJobId, parentJob.getId());
        return updatedResult;
    }

    private ExecutionOutcome recordFailure(
            UUID jobId,
            UUID attemptId,
            String workerId,
            JobAttemptStatus attemptStatus,
            String errorCode,
            String errorMessage,
            Throwable cause
    ) {
        ExecutionOutcome outcome = transactionTemplate.execute(status -> {
            Instant finishedAt = clock.instant();
            JobEntity job = jobRepository.findByIdForUpdate(jobId).orElseThrow();
            JobAttemptEntity attempt = jobAttemptRepository.findById(attemptId).orElseThrow();

            if (!ownsActiveLease(job, workerId)) {
                log.warn("Worker {} lost lease for job {} before recording failure; ignoring state transition",
                        workerId, jobId);
                attempt.markFailed(JobAttemptStatus.FAILED, "LEASE_LOST",
                        "Lease expired or reclaimed before failure recording", finishedAt);
                jobAttemptRepository.save(attempt);
                return ExecutionOutcome.IGNORED;
            }

            attempt.markFailed(attemptStatus, errorCode, errorMessage, finishedAt);
            jobAttemptRepository.save(attempt);

            if (retryPolicy.shouldRetry(job.getAttemptCount(), job.getMaxAttempts(), cause)
                    && JobStateMachine.canTransition(job.getStatus(), JobStatus.RETRY_WAIT)) {
                Instant nextRetryAt = retryPolicy.calculateNextRetryAt(job.getAttemptCount(), finishedAt);
                job.scheduleRetry(errorMessage, nextRetryAt, finishedAt);
                jobRepository.save(job);
                jobEventRepository.save(new JobEventEntity(
                        UUID.randomUUID(),
                        job,
                        JobStatus.PROCESSING,
                        JobStatus.RETRY_WAIT,
                        "JOB_RETRY_SCHEDULED",
                        "Attempt #" + job.getAttemptCount() + " failed; next retry at " + nextRetryAt + ": " + errorMessage,
                        finishedAt
                ));
                publishRealtime(job, "Retry scheduled");
                return ExecutionOutcome.RETRY_WAIT;
            }

            if (JobStateMachine.canTransition(job.getStatus(), JobStatus.DEAD)) {
                String deadReason = retryPolicy.isRetryable(cause)
                        ? "Max attempts (" + job.getMaxAttempts() + ") exhausted: "
                        : "Non-retryable error: ";
                job.markDead(errorMessage, finishedAt);
                jobRepository.save(job);
                jobEventRepository.save(new JobEventEntity(
                        UUID.randomUUID(),
                        job,
                        JobStatus.PROCESSING,
                        JobStatus.DEAD,
                        "JOB_DEAD",
                        deadReason + errorMessage,
                        finishedAt
                ));
                if (workflowService != null && job.getWorkflowId() != null) {
                    workflowService.failOnStepDead(job, errorMessage, finishedAt);
                }
                publishRealtime(job, deadReason + errorMessage);
            }
            return ExecutionOutcome.DEAD;
        });

        return outcome != null ? outcome : ExecutionOutcome.DEAD;
    }

    private void publishRealtime(JobEntity job, String message) {
        if (realtimePublisher != null) {
            realtimePublisher.publishJobUpdate(job, message);
        }
    }

    private boolean ownsActiveLease(JobEntity job, String workerId) {
        return job.getStatus() == JobStatus.PROCESSING && workerId.equals(job.getLeaseOwner());
    }

    private String safeMessage(Throwable throwable) {
        String msg = throwable.getMessage();
        return (msg == null || msg.isBlank()) ? throwable.getClass().getSimpleName() : msg;
    }

    @Override
    public void destroy() {
        executionExecutor.shutdown();
    }
}
