package com.taskmesh.monitoring.realtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskmesh.job.domain.JobEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.UUID;

/**
 * Publishes job and workflow state updates to Redis Pub/Sub so SSE clients
 * connected to the API receive real-time events even when mutations occur on scaled workers.
 */
@Service
public class JobRealtimePublisher {

    public static final String CHANNEL = "taskmesh:realtime";

    private static final Logger log = LoggerFactory.getLogger(JobRealtimePublisher.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public JobRealtimePublisher(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.redisTemplate = redisTemplateProvider.getIfAvailable();
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public void publishJobUpdate(JobEntity job, String message) {
        if (job == null) {
            return;
        }
        publish(new RealtimeJobEvent(
                "JOB",
                job.getId(),
                job.getWorkflowId(),
                job.getUserId(),
                job.getType() != null ? job.getType().name() : null,
                job.getStatus() != null ? job.getStatus().name() : null,
                message,
                clock.instant()
        ));
    }

    public void publishWorkflowUpdate(UUID workflowId, UUID userId, String status, String message) {
        if (workflowId == null) {
            return;
        }
        publish(new RealtimeJobEvent(
                "WORKFLOW",
                workflowId,
                workflowId,
                userId,
                "WORKFLOW_PIPELINE",
                status,
                message,
                clock.instant()
        ));
    }

    public void publish(RealtimeJobEvent event) {
        if (redisTemplate == null) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(event);
            redisTemplate.convertAndSend(CHANNEL, json);
        } catch (Exception ex) {
            log.debug("Skipping real-time Redis publish for {} {}: {}", event.kind(), event.id(), ex.getMessage());
        }
    }
}
