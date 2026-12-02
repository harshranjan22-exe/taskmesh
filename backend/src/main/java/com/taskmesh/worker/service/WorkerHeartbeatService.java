package com.taskmesh.worker.service;

import com.taskmesh.common.config.TaskMeshProperties;
import com.taskmesh.worker.repository.WorkerRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

/**
 * Registers this worker process in PostgreSQL via idempotent upsert, emits
 * periodic heartbeats, and marks the worker STOPPED during graceful shutdown.
 */
@Service
@ConditionalOnProperty(name = "taskmesh.worker.heartbeat-enabled", havingValue = "true")
public class WorkerHeartbeatService {

    private static final Logger log = LoggerFactory.getLogger(WorkerHeartbeatService.class);

    private final WorkerRepository workerRepository;
    private final WorkerIdentity workerIdentity;
    private final WorkerMetricsTracker metricsTracker;
    private final TaskMeshProperties properties;
    private final Clock clock;

    public WorkerHeartbeatService(
            WorkerRepository workerRepository,
            WorkerIdentity workerIdentity,
            WorkerMetricsTracker metricsTracker,
            TaskMeshProperties properties,
            Clock clock
    ) {
        this.workerRepository = workerRepository;
        this.workerIdentity = workerIdentity;
        this.metricsTracker = metricsTracker;
        this.properties = properties;
        this.clock = clock;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void registerOnStartup() {
        Instant now = clock.instant();
        workerRepository.upsertHeartbeat(
                workerIdentity.getWorkerId(),
                workerIdentity.getHostName(),
                properties.getWorker().getConcurrency(),
                0,
                0,
                0,
                now
        );
        log.info("Registered worker {} on host {} (concurrency={})",
                workerIdentity.getWorkerId(),
                workerIdentity.getHostName(),
                properties.getWorker().getConcurrency());
    }

    @Scheduled(
            initialDelayString = "${taskmesh.worker.heartbeat-interval-ms:5000}",
            fixedDelayString = "${taskmesh.worker.heartbeat-interval-ms:5000}"
    )
    @Transactional
    public void sendHeartbeat() {
        workerRepository.upsertHeartbeat(
                workerIdentity.getWorkerId(),
                workerIdentity.getHostName(),
                properties.getWorker().getConcurrency(),
                metricsTracker.getActiveJobs(),
                metricsTracker.drainProcessedDelta(),
                metricsTracker.drainFailedDelta(),
                clock.instant()
        );
    }

    @PreDestroy
    @Transactional
    public void markStoppedOnShutdown() {
        Instant now = clock.instant();
        workerRepository.findById(workerIdentity.getWorkerId()).ifPresent(worker -> {
            worker.markStopped(
                    metricsTracker.drainProcessedDelta(),
                    metricsTracker.drainFailedDelta(),
                    now
            );
            workerRepository.save(worker);
            log.info("Marked worker {} STOPPED during graceful shutdown", worker.getId());
        });
    }
}
