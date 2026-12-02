package com.taskmesh.outbox.service;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Triggers outbox dispatch asynchronously after transaction commit so the caller's
 * JDBC connection is released back to the pool before starting a {@code REQUIRES_NEW}
 * dispatch transaction, preventing connection-pool starvation under concurrent load.
 * A scheduled poller acts as a fallback for bursts or transient broker outages.
 */
@Component
@ConditionalOnProperty(name = "taskmesh.outbox.enabled", havingValue = "true")
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private static final int MAX_POLL_BATCHES_PER_TICK = 10;

    private final OutboxDispatcher outboxDispatcher;
    private final ExecutorService dispatchExecutor;

    public OutboxPublisher(OutboxDispatcher outboxDispatcher) {
        this.outboxDispatcher = outboxDispatcher;
        AtomicInteger threadIndex = new AtomicInteger(1);
        this.dispatchExecutor = new ThreadPoolExecutor(
                2,
                4,
                30L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(1024),
                runnable -> {
                    Thread thread = new Thread(runnable, "outbox-dispatch-" + threadIndex.getAndIncrement());
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy()
        );
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOutboxQueued(OutboxQueuedEvent event) {
        try {
            dispatchExecutor.execute(() -> {
                try {
                    outboxDispatcher.dispatchById(event.outboxEventId());
                } catch (Exception ex) {
                    log.warn("Immediate async outbox dispatch failed for {}; poller will retry",
                            event.outboxEventId(), ex);
                }
            });
        } catch (RejectedExecutionException ex) {
            log.debug("Immediate outbox queue saturated for {}; falling back to scheduled poller",
                    event.outboxEventId());
        }
    }

    @Scheduled(fixedDelayString = "${taskmesh.outbox.poll-interval-ms:1000}")
    public void pollAndPublish() {
        for (int i = 0; i < MAX_POLL_BATCHES_PER_TICK; i++) {
            int dispatched = outboxDispatcher.dispatchDueBatch();
            if (dispatched <= 0) {
                break;
            }
        }
    }

    @PreDestroy
    public void shutdown() {
        dispatchExecutor.shutdown();
    }
}
