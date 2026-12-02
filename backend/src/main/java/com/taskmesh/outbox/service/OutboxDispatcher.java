package com.taskmesh.outbox.service;

import com.taskmesh.common.config.TaskMeshProperties;
import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobEventEntity;
import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobStateMachine;
import com.taskmesh.job.domain.JobStatus;
import com.taskmesh.job.domain.JobType;
import com.taskmesh.job.repository.JobEventRepository;
import com.taskmesh.job.repository.JobRepository;
import com.taskmesh.messaging.JobDispatchMessage;
import com.taskmesh.messaging.RabbitMqConfig;
import com.taskmesh.monitoring.realtime.JobRealtimePublisher;
import com.taskmesh.outbox.domain.OutboxEventEntity;
import com.taskmesh.outbox.repository.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Claims pending outbox rows with row-level locking and publishes durable
 * messages to RabbitMQ using publisher confirms.
 */
@Service
public class OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);
    private static final long CONFIRM_TIMEOUT_SECONDS = 5;

    private final OutboxEventRepository outboxEventRepository;
    private final JobRepository jobRepository;
    private final JobEventRepository jobEventRepository;
    private final RabbitTemplate rabbitTemplate;
    private final TaskMeshProperties properties;
    private final Clock clock;
    private JobRealtimePublisher realtimePublisher;

    @Autowired(required = false)
    public void setRealtimePublisher(JobRealtimePublisher realtimePublisher) {
        this.realtimePublisher = realtimePublisher;
    }

    public OutboxDispatcher(
            OutboxEventRepository outboxEventRepository,
            JobRepository jobRepository,
            JobEventRepository jobEventRepository,
            RabbitTemplate rabbitTemplate,
            TaskMeshProperties properties,
            Clock clock
    ) {
        this.outboxEventRepository = outboxEventRepository;
        this.jobRepository = jobRepository;
        this.jobEventRepository = jobEventRepository;
        this.rabbitTemplate = rabbitTemplate;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void dispatchById(UUID outboxId) {
        outboxEventRepository.claimPendingById(outboxId)
                .ifPresent(this::publishSingleEvent);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int dispatchDueBatch() {
        Instant now = clock.instant();
        List<OutboxEventEntity> events = outboxEventRepository.claimDuePendingEvents(
                now,
                properties.getOutbox().getBatchSize()
        );
        int publishedCount = 0;
        for (OutboxEventEntity event : events) {
            if (publishSingleEvent(event)) {
                publishedCount++;
            }
        }
        return publishedCount;
    }

    private boolean publishSingleEvent(OutboxEventEntity event) {
        Instant now = clock.instant();
        JobEntity job = jobRepository.findById(event.getAggregateId()).orElse(null);

        if (job == null || job.getStatus() == JobStatus.CANCELLED || job.getStatus() == JobStatus.COMPLETED) {
            event.markPublished(now);
            outboxEventRepository.save(event);
            return false;
        }

        try {
            JobDispatchMessage message = new JobDispatchMessage(
                    job.getId(),
                    JobType.valueOf(String.valueOf(event.getPayload().get("type"))),
                    JobPriority.valueOf(String.valueOf(event.getPayload().get("priority")))
            );

            CorrelationData correlationData = new CorrelationData(event.getId().toString());
            rabbitTemplate.convertAndSend(
                    RabbitMqConfig.JOBS_EXCHANGE,
                    event.getRoutingKey(),
                    message,
                    amqpMessage -> {
                        amqpMessage.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                        amqpMessage.getMessageProperties().setMessageId(event.getId().toString());
                        return amqpMessage;
                    },
                    correlationData
            );

            CorrelationData.Confirm confirm = correlationData.getFuture().get(CONFIRM_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!confirm.isAck()) {
                throw new IllegalStateException("RabbitMQ rejected publish: " + confirm.getReason());
            }

            // Conditional SQL update ensures we never overwrite PROCESSING/COMPLETED if a worker already picked up the message
            if (JobStateMachine.canTransition(JobStatus.CREATED, JobStatus.QUEUED)) {
                int updated = jobRepository.transitionStatusIfExpected(
                        job.getId(),
                        JobStatus.CREATED,
                        JobStatus.QUEUED,
                        now
                );
                if (updated == 1) {
                    jobEventRepository.save(new JobEventEntity(
                            UUID.randomUUID(),
                            jobRepository.getReferenceById(job.getId()),
                            JobStatus.CREATED,
                            JobStatus.QUEUED,
                            "JOB_QUEUED",
                            "Dispatched to RabbitMQ (" + event.getRoutingKey() + ")",
                            now
                    ));
                }
            }

            event.markPublished(now);
            outboxEventRepository.save(event);
            if (realtimePublisher != null) {
                realtimePublisher.publishJobUpdate(job, "Queued on " + event.getRoutingKey());
            }
            log.info("Published outbox event {} for job {} to {}", event.getId(), job.getId(), event.getRoutingKey());
            return true;
        } catch (Exception ex) {
            Instant retryAt = now.plusSeconds(properties.getOutbox().getRetryDelaySeconds());
            event.scheduleRetry(ex.getMessage(), retryAt);
            outboxEventRepository.save(event);
            log.warn("Failed to publish outbox event {} for job {} (attempt {}): {}",
                    event.getId(), event.getAggregateId(), event.getAttempts(), ex.getMessage());
            return false;
        }
    }
}
