package com.taskmesh.worker.consumer;

import com.rabbitmq.client.Channel;
import com.taskmesh.messaging.JobDispatchMessage;
import com.taskmesh.messaging.RabbitMqConfig;
import com.taskmesh.worker.service.JobExecutionService;
import com.taskmesh.worker.service.JobExecutionService.ExecutionOutcome;
import com.taskmesh.worker.service.WorkerIdentity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Consumes job dispatch messages from priority queues and manually acknowledges
 * messages only after execution outcomes are durably saved in PostgreSQL.
 * Exhausted or non-retryable jobs (ExecutionOutcome.DEAD) are rejected to the
 * dead-letter exchange so they are isolated in taskmesh.jobs.dlq.
 */
@Component
public class JobConsumer {

    private static final Logger log = LoggerFactory.getLogger(JobConsumer.class);

    private final JobExecutionService executionService;
    private final WorkerIdentity workerIdentity;

    public JobConsumer(JobExecutionService executionService, WorkerIdentity workerIdentity) {
        this.executionService = executionService;
        this.workerIdentity = workerIdentity;
    }

    @RabbitListener(queues = RabbitMqConfig.HIGH_QUEUE)
    public void consumeHighPriority(
            JobDispatchMessage message,
            Channel channel,
            @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag
    ) throws IOException {
        handleDelivery(message, channel, deliveryTag);
    }

    @RabbitListener(queues = RabbitMqConfig.MEDIUM_QUEUE)
    public void consumeMediumPriority(
            JobDispatchMessage message,
            Channel channel,
            @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag
    ) throws IOException {
        handleDelivery(message, channel, deliveryTag);
    }

    @RabbitListener(queues = RabbitMqConfig.LOW_QUEUE)
    public void consumeLowPriority(
            JobDispatchMessage message,
            Channel channel,
            @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag
    ) throws IOException {
        handleDelivery(message, channel, deliveryTag);
    }

    private void handleDelivery(JobDispatchMessage message, Channel channel, long deliveryTag) throws IOException {
        if (message == null || message.jobId() == null) {
            log.error("Rejecting malformed message without jobId (deliveryTag={})", deliveryTag);
            channel.basicNack(deliveryTag, false, false);
            return;
        }

        try {
            ExecutionOutcome outcome = executionService.processJob(message.jobId(), workerIdentity.getWorkerId());
            if (outcome == ExecutionOutcome.DEAD) {
                log.warn("Routing dead job {} to dead-letter queue", message.jobId());
                channel.basicNack(deliveryTag, false, false);
            } else {
                channel.basicAck(deliveryTag, false);
            }
        } catch (Exception ex) {
            log.error("Failed to durably record outcome for job {}; rejecting to DLQ", message.jobId(), ex);
            channel.basicNack(deliveryTag, false, false);
        }
    }
}
