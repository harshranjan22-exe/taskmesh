package com.taskmesh.job.service;

import com.taskmesh.common.config.TaskMeshProperties;
import com.taskmesh.common.exception.ForbiddenOperationException;
import com.taskmesh.common.exception.IdempotencyConflictException;
import com.taskmesh.common.exception.InvalidJobStateException;
import com.taskmesh.common.exception.ResourceNotFoundException;
import com.taskmesh.idempotency.domain.IdempotencyRecordEntity;
import com.taskmesh.idempotency.repository.IdempotencyRecordRepository;
import com.taskmesh.idempotency.service.RequestHashCalculator;
import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobEventEntity;
import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobStateMachine;
import com.taskmesh.job.domain.JobStatus;
import com.taskmesh.job.domain.JobType;
import com.taskmesh.job.dto.CreateJobRequest;
import com.taskmesh.job.dto.JobAttemptResponse;
import com.taskmesh.job.dto.JobEventResponse;
import com.taskmesh.job.dto.JobResponse;
import com.taskmesh.job.dto.JobSubmissionResult;
import com.taskmesh.job.dto.JobSummaryResponse;
import com.taskmesh.job.dto.PageResponse;
import com.taskmesh.job.repository.JobAttemptRepository;
import com.taskmesh.job.repository.JobEventRepository;
import com.taskmesh.job.repository.JobRepository;
import com.taskmesh.monitoring.realtime.JobRealtimePublisher;
import com.taskmesh.outbox.service.OutboxService;
import com.taskmesh.security.AuthenticatedPrincipal;
import com.taskmesh.security.CurrentUserProvider;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.hibernate.query.criteria.JpaExpression;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Core application service managing job creation, user-scoped idempotency,
 * ownership enforcement, queries, cancellation, and manual retries.
 */
@Service
public class JobService {

    private static final int DEFAULT_MAX_ATTEMPTS = 3;
    private static final String DEFAULT_IDEMPOTENCY_SCOPE = "anonymous";

    private final JobRepository jobRepository;
    private final JobAttemptRepository jobAttemptRepository;
    private final JobEventRepository jobEventRepository;
    private final OutboxService outboxService;
    private final IdempotencyRecordRepository idempotencyRecordRepository;
    private final RequestHashCalculator requestHashCalculator;
    private final TaskMeshProperties properties;
    private final CurrentUserProvider currentUserProvider;
    private final TransactionOperations transactionOperations;
    private final Clock clock;
    private JobRealtimePublisher realtimePublisher;

    @Autowired(required = false)
    public void setRealtimePublisher(JobRealtimePublisher realtimePublisher) {
        this.realtimePublisher = realtimePublisher;
    }

    @Autowired
    public JobService(
            JobRepository jobRepository,
            JobAttemptRepository jobAttemptRepository,
            JobEventRepository jobEventRepository,
            OutboxService outboxService,
            IdempotencyRecordRepository idempotencyRecordRepository,
            RequestHashCalculator requestHashCalculator,
            TaskMeshProperties properties,
            CurrentUserProvider currentUserProvider,
            PlatformTransactionManager transactionManager,
            Clock clock
    ) {
        this(
                jobRepository,
                jobAttemptRepository,
                jobEventRepository,
                outboxService,
                idempotencyRecordRepository,
                requestHashCalculator,
                properties,
                currentUserProvider,
                new TransactionTemplate(transactionManager),
                clock
        );
    }

    JobService(
            JobRepository jobRepository,
            JobAttemptRepository jobAttemptRepository,
            JobEventRepository jobEventRepository,
            OutboxService outboxService,
            IdempotencyRecordRepository idempotencyRecordRepository,
            RequestHashCalculator requestHashCalculator,
            TaskMeshProperties properties,
            CurrentUserProvider currentUserProvider,
            TransactionOperations transactionOperations,
            Clock clock
    ) {
        this.jobRepository = jobRepository;
        this.jobAttemptRepository = jobAttemptRepository;
        this.jobEventRepository = jobEventRepository;
        this.outboxService = outboxService;
        this.idempotencyRecordRepository = idempotencyRecordRepository;
        this.requestHashCalculator = requestHashCalculator;
        this.properties = properties;
        this.currentUserProvider = currentUserProvider;
        this.transactionOperations = transactionOperations;
        this.clock = clock;
    }

    public JobResponse createJob(CreateJobRequest request) {
        return submitJob(request, null).job();
    }

    public JobSubmissionResult submitJob(CreateJobRequest request, String headerIdempotencyKey) {
        String effectiveKey = resolveIdempotencyKey(headerIdempotencyKey, request.idempotencyKey());
        JobPriority priority = request.priority() != null ? request.priority() : JobPriority.MEDIUM;
        int maxAttempts = request.maxAttempts() != null ? request.maxAttempts() : DEFAULT_MAX_ATTEMPTS;

        AuthenticatedPrincipal principal = currentUserProvider.getCurrentPrincipal().orElse(null);
        UUID ownerUserId = principal != null ? principal.userId() : null;
        String scopeKey = ownerUserId != null ? ownerUserId.toString() : DEFAULT_IDEMPOTENCY_SCOPE;

        if (effectiveKey == null) {
            JobResponse created = transactionOperations.execute(status ->
                    persistNewJob(request, priority, maxAttempts, null, ownerUserId));
            return new JobSubmissionResult(created, false);
        }

        String requestHash = requestHashCalculator.hashCreateJobRequest(
                request.type(),
                priority,
                maxAttempts,
                request.payload()
        );

        try {
            return transactionOperations.execute(status ->
                    submitWithIdempotency(request, priority, maxAttempts, effectiveKey, scopeKey, requestHash, ownerUserId));
        } catch (DataIntegrityViolationException ex) {
            return transactionOperations.execute(status ->
                    resolveConcurrentIdempotencyConflict(scopeKey, effectiveKey, requestHash, ex));
        }
    }

    @Transactional(readOnly = true)
    public JobResponse getJob(UUID id) {
        JobEntity job = findAuthorizedJobOrThrow(id);
        return getJobResponseWithEvents(job);
    }

    @Transactional(readOnly = true)
    public PageResponse<JobSummaryResponse> listJobs(JobStatus status, JobPriority priority, Pageable pageable) {
        return listJobs(status, priority, null, null, pageable);
    }

    @Transactional(readOnly = true)
    public PageResponse<JobSummaryResponse> listJobs(
            JobStatus status,
            JobPriority priority,
            JobType type,
            String search,
            Pageable pageable
    ) {
        AuthenticatedPrincipal principal = currentUserProvider.getCurrentPrincipal().orElse(null);
        UUID scopedUserId = (principal != null && !principal.isAdmin()) ? principal.userId() : null;
        Specification<JobEntity> spec = buildFilterSpecification(status, priority, type, search, scopedUserId);
        Page<JobSummaryResponse> page = jobRepository.findAll(spec, pageable)
                .map(JobSummaryResponse::from);
        return PageResponse.from(page);
    }

    @Transactional(readOnly = true)
    public List<JobAttemptResponse> getJobAttempts(UUID id) {
        findAuthorizedJobOrThrow(id);
        return jobAttemptRepository.findByJobIdOrderByAttemptNumberAsc(id)
                .stream()
                .map(JobAttemptResponse::from)
                .toList();
    }

    @Transactional
    public JobResponse cancelJob(UUID id) {
        JobEntity job = findAuthorizedJobOrThrow(id);
        JobStatus previousStatus = job.getStatus();

        if (!JobStateMachine.isCancellable(previousStatus)
                || !JobStateMachine.canTransition(previousStatus, JobStatus.CANCELLED)) {
            throw new InvalidJobStateException(
                    "Job " + id + " cannot be cancelled from status " + previousStatus
            );
        }

        Instant now = clock.instant();
        job.setStatus(JobStatus.CANCELLED, now);
        JobEntity savedJob = jobRepository.save(job);
        recordEvent(
                savedJob,
                previousStatus,
                JobStatus.CANCELLED,
                "JOB_CANCELLED",
                "Job cancelled via API",
                now
        );
        if (realtimePublisher != null) {
            realtimePublisher.publishJobUpdate(savedJob, "Cancelled via API");
        }

        return getJobResponseWithEvents(savedJob);
    }

    @Transactional
    public JobResponse retryJob(UUID id) {
        JobEntity job = findAuthorizedJobOrThrow(id);
        JobStatus previousStatus = job.getStatus();

        if (!JobStateMachine.isEligibleForManualRetry(previousStatus)
                || !JobStateMachine.canTransition(previousStatus, JobStatus.QUEUED)) {
            throw new InvalidJobStateException(
                    "Job " + id + " is not eligible for retry in status " + previousStatus
            );
        }

        Instant now = clock.instant();
        job.resetForRetry(now);
        JobEntity savedJob = jobRepository.save(job);
        recordEvent(
                savedJob,
                previousStatus,
                JobStatus.QUEUED,
                "JOB_RETRY_REQUESTED",
                "Manual retry requested via API",
                now
        );
        outboxService.enqueueJobDispatch(savedJob);
        if (realtimePublisher != null) {
            realtimePublisher.publishJobUpdate(savedJob, "Manual retry queued");
        }

        return getJobResponseWithEvents(savedJob);
    }

    private JobSubmissionResult submitWithIdempotency(
            CreateJobRequest request,
            JobPriority priority,
            int maxAttempts,
            String idempotencyKey,
            String scopeKey,
            String requestHash,
            UUID ownerUserId
    ) {
        Instant now = clock.instant();
        IdempotencyRecordEntity existing = idempotencyRecordRepository
                .findByScopeKeyAndIdempotencyKey(scopeKey, idempotencyKey)
                .orElse(null);

        if (existing != null) {
            if (existing.getExpiresAt().isAfter(now)) {
                if (!existing.getRequestHash().equals(requestHash)) {
                    throw new IdempotencyConflictException(
                            "Idempotency key '" + idempotencyKey + "' was already used with a different request payload"
                    );
                }
                return new JobSubmissionResult(getJobResponseWithEvents(existing.getJob()), true);
            }
            idempotencyRecordRepository.delete(existing);
            idempotencyRecordRepository.flush();
        }

        JobEntity savedJob = persistNewJobEntity(request, priority, maxAttempts, idempotencyKey, ownerUserId, now);
        Instant expiresAt = now.plus(properties.getIdempotency().getTtlHours(), ChronoUnit.HOURS);
        IdempotencyRecordEntity record = new IdempotencyRecordEntity(
                UUID.randomUUID(),
                scopeKey,
                idempotencyKey,
                requestHash,
                savedJob,
                now,
                expiresAt
        );
        idempotencyRecordRepository.save(record);

        JobEventEntity createdEvent = recordEvent(
                savedJob,
                null,
                JobStatus.CREATED,
                "JOB_CREATED",
                "Job submitted and persisted",
                now
        );
        outboxService.enqueueJobDispatch(savedJob);
        return new JobSubmissionResult(JobResponse.from(savedJob, List.of(JobEventResponse.from(createdEvent))), false);
    }

    private JobSubmissionResult resolveConcurrentIdempotencyConflict(
            String scopeKey,
            String idempotencyKey,
            String requestHash,
            DataIntegrityViolationException originalException
    ) {
        IdempotencyRecordEntity existing = idempotencyRecordRepository
                .findByScopeKeyAndIdempotencyKey(scopeKey, idempotencyKey)
                .orElseThrow(() -> originalException);

        if (!existing.getRequestHash().equals(requestHash)) {
            throw new IdempotencyConflictException(
                    "Idempotency key '" + idempotencyKey + "' was already used with a different request payload"
            );
        }
        return new JobSubmissionResult(getJobResponseWithEvents(existing.getJob()), true);
    }

    private JobResponse persistNewJob(
            CreateJobRequest request,
            JobPriority priority,
            int maxAttempts,
            String idempotencyKey,
            UUID ownerUserId
    ) {
        Instant now = clock.instant();
        JobEntity savedJob = persistNewJobEntity(request, priority, maxAttempts, idempotencyKey, ownerUserId, now);
        JobEventEntity createdEvent = recordEvent(
                savedJob,
                null,
                JobStatus.CREATED,
                "JOB_CREATED",
                "Job submitted and persisted",
                now
        );
        outboxService.enqueueJobDispatch(savedJob);
        if (realtimePublisher != null) {
            realtimePublisher.publishJobUpdate(savedJob, "Job submitted");
        }
        return JobResponse.from(savedJob, List.of(JobEventResponse.from(createdEvent)));
    }

    private JobEntity persistNewJobEntity(
            CreateJobRequest request,
            JobPriority priority,
            int maxAttempts,
            String idempotencyKey,
            UUID ownerUserId,
            Instant now
    ) {
        JobEntity job = new JobEntity(
                UUID.randomUUID(),
                request.type(),
                JobStatus.CREATED,
                priority,
                request.payload(),
                maxAttempts,
                idempotencyKey,
                ownerUserId,
                now
        );
        return jobRepository.save(job);
    }

    private String resolveIdempotencyKey(String headerKey, String bodyKey) {
        String normalizedHeader = normalizeKey(headerKey);
        String normalizedBody = normalizeKey(bodyKey);

        if (normalizedHeader != null && normalizedBody != null && !normalizedHeader.equals(normalizedBody)) {
            throw new IllegalArgumentException(
                    "Idempotency-Key header and body idempotencyKey must match when both are provided"
            );
        }

        String effective = normalizedHeader != null ? normalizedHeader : normalizedBody;
        if (effective != null && effective.length() > 128) {
            throw new IllegalArgumentException("Idempotency-Key must not exceed 128 characters");
        }
        return effective;
    }

    private String normalizeKey(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private JobEntity findAuthorizedJobOrThrow(UUID id) {
        JobEntity job = jobRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found: " + id));
        AuthenticatedPrincipal principal = currentUserProvider.getCurrentPrincipal().orElse(null);
        if (principal != null && !principal.isAdmin() && !principal.userId().equals(job.getUserId())) {
            throw new ForbiddenOperationException("You do not have permission to access job " + id);
        }
        return job;
    }

    private JobEventEntity recordEvent(
            JobEntity job,
            JobStatus fromStatus,
            JobStatus toStatus,
            String eventType,
            String message,
            Instant timestamp
    ) {
        JobEventEntity event = new JobEventEntity(
                UUID.randomUUID(),
                job,
                fromStatus,
                toStatus,
                eventType,
                message,
                timestamp
        );
        return jobEventRepository.save(event);
    }

    private JobResponse getJobResponseWithEvents(JobEntity job) {
        List<JobEventResponse> events = jobEventRepository.findByJobIdOrderByCreatedAtAsc(job.getId())
                .stream()
                .map(JobEventResponse::from)
                .toList();
        return JobResponse.from(job, events);
    }

    private Specification<JobEntity> buildFilterSpecification(
            JobStatus status,
            JobPriority priority,
            JobType type,
            String search,
            UUID scopedUserId
    ) {
        return (root, query, criteriaBuilder) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (scopedUserId != null) {
                predicates.add(criteriaBuilder.equal(root.get("userId"), scopedUserId));
            }
            if (status != null) {
                predicates.add(criteriaBuilder.equal(root.get("status"), status));
            }
            if (priority != null) {
                predicates.add(criteriaBuilder.equal(root.get("priority"), priority));
            }
            if (type != null) {
                predicates.add(criteriaBuilder.equal(root.get("type"), type));
            }
            if (search != null && !search.isBlank()) {
                String trimmed = search.trim();
                String pattern = "%" + trimmed.toLowerCase() + "%";
                List<Predicate> searchPredicates = new ArrayList<>();
                if (criteriaBuilder instanceof HibernateCriteriaBuilder hcb
                        && root.get("id") instanceof JpaExpression<?> idExpr) {
                    Expression<String> idAsText = hcb.cast(idExpr, String.class);
                    searchPredicates.add(criteriaBuilder.like(criteriaBuilder.lower(idAsText), pattern));
                } else {
                    try {
                        searchPredicates.add(criteriaBuilder.equal(root.get("id"), UUID.fromString(trimmed)));
                    } catch (IllegalArgumentException ignored) {
                        // Non-UUID search string falls back to text columns
                    }
                }
                searchPredicates.add(criteriaBuilder.like(criteriaBuilder.lower(root.get("type").as(String.class)), pattern));
                searchPredicates.add(criteriaBuilder.like(criteriaBuilder.lower(root.get("lastError")), pattern));
                searchPredicates.add(criteriaBuilder.like(criteriaBuilder.lower(root.get("idempotencyKey")), pattern));
                predicates.add(criteriaBuilder.or(searchPredicates.toArray(Predicate[]::new)));
            }
            return criteriaBuilder.and(predicates.toArray(Predicate[]::new));
        };
    }
}
