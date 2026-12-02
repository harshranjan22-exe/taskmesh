package com.taskmesh.scheduler.service;

import com.taskmesh.common.exception.ForbiddenOperationException;
import com.taskmesh.common.exception.InvalidJobStateException;
import com.taskmesh.common.exception.ResourceNotFoundException;
import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.dto.PageResponse;
import com.taskmesh.scheduler.domain.ScheduledJobEntity;
import com.taskmesh.scheduler.domain.ScheduledJobStatus;
import com.taskmesh.scheduler.dto.CreateScheduledJobRequest;
import com.taskmesh.scheduler.dto.ScheduledJobResponse;
import com.taskmesh.scheduler.repository.ScheduledJobRepository;
import com.taskmesh.security.AuthenticatedPrincipal;
import com.taskmesh.security.CurrentUserProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.UUID;

/**
 * Manages creation, user-scoped inspection, and cancellation of one-time scheduled jobs.
 */
@Service
public class ScheduledJobService {

    private static final int DEFAULT_MAX_ATTEMPTS = 3;

    private final ScheduledJobRepository scheduledJobRepository;
    private final CurrentUserProvider currentUserProvider;
    private final Clock clock;

    public ScheduledJobService(
            ScheduledJobRepository scheduledJobRepository,
            CurrentUserProvider currentUserProvider,
            Clock clock
    ) {
        this.scheduledJobRepository = scheduledJobRepository;
        this.currentUserProvider = currentUserProvider;
        this.clock = clock;
    }

    @Transactional
    public ScheduledJobResponse createScheduledJob(CreateScheduledJobRequest request) {
        Instant now = clock.instant();
        JobPriority priority = request.priority() != null ? request.priority() : JobPriority.MEDIUM;
        int maxAttempts = request.maxAttempts() != null ? request.maxAttempts() : DEFAULT_MAX_ATTEMPTS;
        UUID ownerUserId = currentUserProvider.getCurrentPrincipal()
                .map(AuthenticatedPrincipal::userId)
                .orElse(null);

        String normalizedCron = request.cronExpression() != null && !request.cronExpression().isBlank()
                ? request.cronExpression().trim()
                : null;
        Instant scheduledFor = request.scheduledFor();

        if (normalizedCron != null) {
            CronExpression cron = CronExpression.parse(normalizedCron);
            if (scheduledFor == null) {
                ZonedDateTime next = cron.next(ZonedDateTime.ofInstant(now, ZoneOffset.UTC));
                if (next == null) {
                    throw new IllegalArgumentException("Cron expression has no upcoming execution time: " + normalizedCron);
                }
                scheduledFor = next.toInstant();
            }
        } else if (scheduledFor == null) {
            throw new IllegalArgumentException("scheduledFor timestamp or cronExpression is required");
        }

        ScheduledJobEntity entity = new ScheduledJobEntity(
                UUID.randomUUID(),
                request.type(),
                priority,
                request.payload(),
                maxAttempts,
                scheduledFor,
                normalizedCron,
                ownerUserId,
                now
        );

        return ScheduledJobResponse.from(scheduledJobRepository.save(entity));
    }

    @Transactional(readOnly = true)
    public ScheduledJobResponse getScheduledJob(UUID id) {
        return ScheduledJobResponse.from(findAuthorizedOrThrow(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<ScheduledJobResponse> listScheduledJobs(ScheduledJobStatus status, Pageable pageable) {
        AuthenticatedPrincipal principal = currentUserProvider.getCurrentPrincipal().orElse(null);
        Page<ScheduledJobEntity> page;
        if (principal != null && !principal.isAdmin()) {
            page = status != null
                    ? scheduledJobRepository.findByUserIdAndStatus(principal.userId(), status, pageable)
                    : scheduledJobRepository.findByUserId(principal.userId(), pageable);
        } else {
            page = status != null
                    ? scheduledJobRepository.findByStatus(status, pageable)
                    : scheduledJobRepository.findAll(pageable);
        }
        return PageResponse.from(page.map(ScheduledJobResponse::from));
    }

    @Transactional
    public ScheduledJobResponse cancelScheduledJob(UUID id) {
        ScheduledJobEntity entity = findAuthorizedOrThrow(id);
        if (entity.getStatus() != ScheduledJobStatus.SCHEDULED) {
            throw new InvalidJobStateException(
                    "Scheduled job " + id + " cannot be cancelled in status " + entity.getStatus()
            );
        }

        entity.markCancelled(clock.instant());
        return ScheduledJobResponse.from(scheduledJobRepository.save(entity));
    }

    private ScheduledJobEntity findAuthorizedOrThrow(UUID id) {
        ScheduledJobEntity entity = scheduledJobRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Scheduled job not found: " + id));
        AuthenticatedPrincipal principal = currentUserProvider.getCurrentPrincipal().orElse(null);
        if (principal != null && !principal.isAdmin() && !principal.userId().equals(entity.getUserId())) {
            throw new ForbiddenOperationException("You do not have permission to access scheduled job " + id);
        }
        return entity;
    }
}
