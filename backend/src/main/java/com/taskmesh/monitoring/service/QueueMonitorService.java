package com.taskmesh.monitoring.service;

import com.taskmesh.messaging.RabbitMqConfig;
import com.taskmesh.monitoring.dto.QueueInfoResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.QueueInformation;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Queries live queue depths and consumer counts from RabbitMQ.
 */
@Service
public class QueueMonitorService {

    private static final Logger log = LoggerFactory.getLogger(QueueMonitorService.class);

    private record QueueSpec(String name, String category, boolean deadLetterQueue) {
    }

    private static final List<QueueSpec> MONITORED_QUEUES = List.of(
            new QueueSpec(RabbitMqConfig.HIGH_QUEUE, "HIGH", false),
            new QueueSpec(RabbitMqConfig.MEDIUM_QUEUE, "MEDIUM", false),
            new QueueSpec(RabbitMqConfig.LOW_QUEUE, "LOW", false),
            new QueueSpec(RabbitMqConfig.DLQ_QUEUE, "DLQ", true)
    );

    private final AmqpAdmin amqpAdmin;

    public QueueMonitorService(AmqpAdmin amqpAdmin) {
        this.amqpAdmin = amqpAdmin;
    }

    public List<QueueInfoResponse> getQueues() {
        return MONITORED_QUEUES.stream()
                .map(this::inspectQueue)
                .toList();
    }

    private QueueInfoResponse inspectQueue(QueueSpec spec) {
        try {
            QueueInformation info = amqpAdmin.getQueueInfo(spec.name());
            if (info == null) {
                return new QueueInfoResponse(spec.name(), spec.category(), 0, 0, spec.deadLetterQueue(), false);
            }
            return new QueueInfoResponse(
                    spec.name(),
                    spec.category(),
                    info.getMessageCount(),
                    info.getConsumerCount(),
                    spec.deadLetterQueue(),
                    true
            );
        } catch (Exception ex) {
            log.debug("Could not inspect queue {}: {}", spec.name(), ex.getMessage());
            return new QueueInfoResponse(spec.name(), spec.category(), 0, 0, spec.deadLetterQueue(), false);
        }
    }
}
