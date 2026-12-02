package com.taskmesh.outbox.service;

import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.messaging.RabbitMqConfig;
import com.taskmesh.outbox.domain.OutboxEventEntity;
import com.taskmesh.outbox.repository.OutboxEventRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;

/**
 * Writes outbox records inside the caller's database transaction and notifies
 * the post-commit dispatcher.
 */
@Service
public class OutboxService {

    private final OutboxEventRepository outboxEventRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    public OutboxService(
            OutboxEventRepository outboxEventRepository,
            ApplicationEventPublisher eventPublisher,
            Clock clock
    ) {
        this.outboxEventRepository = outboxEventRepository;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    public OutboxEventEntity enqueueJobDispatch(JobEntity job) {
        UUID outboxId = UUID.randomUUID();
        String routingKey = RabbitMqConfig.routingKeyFor(job.getPriority());
        Map<String, Object> payload = Map.of(
                "jobId", job.getId().toString(),
                "type", job.getType().name(),
                "priority", job.getPriority().name()
        );

        OutboxEventEntity outboxEvent = new OutboxEventEntity(
                outboxId,
                "JOB",
                job.getId(),
                "JOB_DISPATCH",
                routingKey,
                payload,
                clock.instant()
        );

        OutboxEventEntity saved = outboxEventRepository.save(outboxEvent);
        eventPublisher.publishEvent(new OutboxQueuedEvent(saved.getId()));
        return saved;
    }
}
