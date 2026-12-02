package com.taskmesh.monitoring.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskmesh.common.config.TaskMeshProperties;
import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobStatus;
import com.taskmesh.job.dto.JobSummaryResponse;
import com.taskmesh.job.repository.JobAttemptRepository;
import com.taskmesh.job.repository.JobRepository;
import com.taskmesh.monitoring.dto.DashboardStatsResponse;
import com.taskmesh.monitoring.dto.QueueInfoResponse;
import com.taskmesh.security.AuthenticatedPrincipal;
import com.taskmesh.security.CurrentUserProvider;
import com.taskmesh.worker.domain.WorkerStatus;
import com.taskmesh.worker.repository.WorkerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * Computes real system metrics from PostgreSQL and RabbitMQ (scoped to the
 * authenticated user unless ADMIN), using Redis as a short-TTL read cache.
 */
@Service
public class DashboardStatsService {

    private static final Logger log = LoggerFactory.getLogger(DashboardStatsService.class);
    static final String CACHE_KEY_PREFIX = "taskmesh:dashboard:stats:";

    private static final List<JobStatus> PENDING_STATUSES = List.of(
            JobStatus.CREATED, JobStatus.QUEUED, JobStatus.RETRY_WAIT
    );

    private final JobRepository jobRepository;
    private final JobAttemptRepository jobAttemptRepository;
    private final WorkerRepository workerRepository;
    private final QueueMonitorService queueMonitorService;
    private final CurrentUserProvider currentUserProvider;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final TaskMeshProperties properties;
    private final Clock clock;

    public DashboardStatsService(
            JobRepository jobRepository,
            JobAttemptRepository jobAttemptRepository,
            WorkerRepository workerRepository,
            QueueMonitorService queueMonitorService,
            CurrentUserProvider currentUserProvider,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            TaskMeshProperties properties,
            Clock clock
    ) {
        this.jobRepository = jobRepository;
        this.jobAttemptRepository = jobAttemptRepository;
        this.workerRepository = workerRepository;
        this.queueMonitorService = queueMonitorService;
        this.currentUserProvider = currentUserProvider;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public DashboardStatsResponse getStats() {
        AuthenticatedPrincipal principal = currentUserProvider.getCurrentPrincipal().orElse(null);
        UUID scopedUserId = (principal != null && !principal.isAdmin()) ? principal.userId() : null;
        String cacheKey = CACHE_KEY_PREFIX + (scopedUserId != null ? scopedUserId : "global");

        DashboardStatsResponse cached = readFromCache(cacheKey);
        if (cached != null) {
            return cached;
        }

        DashboardStatsResponse fresh = computeStats(scopedUserId);
        writeToCache(cacheKey, fresh);
        return fresh;
    }

    private DashboardStatsResponse computeStats(UUID scopedUserId) {
        Instant now = clock.instant();
        Instant oneHourAgo = now.minus(1, ChronoUnit.HOURS);

        long totalJobs = scopedUserId != null
                ? jobRepository.countByUserId(scopedUserId)
                : jobRepository.count();
        long pendingJobs = scopedUserId != null
                ? jobRepository.countByUserIdAndStatusIn(scopedUserId, PENDING_STATUSES)
                : jobRepository.countByStatusIn(PENDING_STATUSES);
        long processingJobs = scopedUserId != null
                ? jobRepository.countByUserIdAndStatus(scopedUserId, JobStatus.PROCESSING)
                : jobRepository.countByStatus(JobStatus.PROCESSING);
        long completedJobs = scopedUserId != null
                ? jobRepository.countByUserIdAndStatus(scopedUserId, JobStatus.COMPLETED)
                : jobRepository.countByStatus(JobStatus.COMPLETED);
        long failedJobs = scopedUserId != null
                ? jobRepository.countByUserIdAndStatus(scopedUserId, JobStatus.FAILED)
                : jobRepository.countByStatus(JobStatus.FAILED);
        long deadJobs = scopedUserId != null
                ? jobRepository.countByUserIdAndStatus(scopedUserId, JobStatus.DEAD)
                : jobRepository.countByStatus(JobStatus.DEAD);
        long cancelledJobs = scopedUserId != null
                ? jobRepository.countByUserIdAndStatus(scopedUserId, JobStatus.CANCELLED)
                : jobRepository.countByStatus(JobStatus.CANCELLED);

        Double avgDuration = scopedUserId != null
                ? jobAttemptRepository.findAverageDurationMsByUserId(scopedUserId)
                : jobAttemptRepository.findAverageDurationMs();
        double averageExecutionTimeMs = avgDuration != null ? Math.round(avgDuration * 100.0) / 100.0 : 0.0;

        long completedLastHour = scopedUserId != null
                ? jobRepository.countByUserIdAndStatusAndCompletedAtGreaterThanEqual(
                        scopedUserId, JobStatus.COMPLETED, oneHourAgo)
                : jobRepository.countByStatusAndCompletedAtGreaterThanEqual(JobStatus.COMPLETED, oneHourAgo);
        double jobsPerMinute = Math.round((completedLastHour / 60.0) * 100.0) / 100.0;

        List<QueueInfoResponse> queues = queueMonitorService.getQueues();
        long totalQueueDepth = queues.stream()
                .filter(q -> !q.deadLetterQueue())
                .mapToLong(QueueInfoResponse::messageCount)
                .sum();
        long dlqDepth = queues.stream()
                .filter(QueueInfoResponse::deadLetterQueue)
                .mapToLong(QueueInfoResponse::messageCount)
                .sum();

        long activeWorkers = workerRepository.countByStatus(WorkerStatus.UP);
        long totalWorkers = workerRepository.count();

        List<JobEntity> recentEntities = scopedUserId != null
                ? jobRepository.findTop10ByUserIdOrderByCreatedAtDesc(scopedUserId)
                : jobRepository.findTop10ByOrderByCreatedAtDesc();
        List<JobSummaryResponse> recentJobs = recentEntities.stream()
                .map(JobSummaryResponse::from)
                .toList();

        return new DashboardStatsResponse(
                totalJobs,
                pendingJobs,
                processingJobs,
                completedJobs,
                failedJobs,
                deadJobs,
                cancelledJobs,
                averageExecutionTimeMs,
                completedLastHour,
                jobsPerMinute,
                totalQueueDepth,
                dlqDepth,
                activeWorkers,
                totalWorkers,
                recentJobs,
                now
        );
    }

    private DashboardStatsResponse readFromCache(String cacheKey) {
        if (!properties.getDashboard().isCacheEnabled()) {
            return null;
        }
        try {
            String raw = redisTemplate.opsForValue().get(cacheKey);
            if (raw == null || raw.isBlank()) {
                return null;
            }
            return objectMapper.readValue(raw, DashboardStatsResponse.class);
        } catch (Exception ex) {
            log.debug("Redis cache miss/unavailable for dashboard stats: {}", ex.getMessage());
            return null;
        }
    }

    private void writeToCache(String cacheKey, DashboardStatsResponse stats) {
        if (!properties.getDashboard().isCacheEnabled()) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(stats);
            Duration ttl = Duration.ofSeconds(Math.max(1, properties.getDashboard().getCacheTtlSeconds()));
            redisTemplate.opsForValue().set(cacheKey, json, ttl);
        } catch (Exception ex) {
            log.debug("Could not cache dashboard stats in Redis: {}", ex.getMessage());
        }
    }
}
