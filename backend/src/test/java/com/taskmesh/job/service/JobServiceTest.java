package com.taskmesh.job.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskmesh.common.config.TaskMeshProperties;
import com.taskmesh.common.exception.IdempotencyConflictException;
import com.taskmesh.common.exception.InvalidJobStateException;
import com.taskmesh.common.exception.ResourceNotFoundException;
import com.taskmesh.idempotency.domain.IdempotencyRecordEntity;
import com.taskmesh.idempotency.repository.IdempotencyRecordRepository;
import com.taskmesh.idempotency.service.RequestHashCalculator;
import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobEventEntity;
import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobStatus;
import com.taskmesh.job.domain.JobType;
import com.taskmesh.job.dto.CreateJobRequest;
import com.taskmesh.job.dto.JobResponse;
import com.taskmesh.job.dto.JobSubmissionResult;
import com.taskmesh.job.repository.JobAttemptRepository;
import com.taskmesh.job.repository.JobEventRepository;
import com.taskmesh.job.repository.JobRepository;
import com.taskmesh.outbox.service.OutboxService;
import com.taskmesh.security.CurrentUserProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JobServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-01T10:00:00Z");

    @Mock
    private JobRepository jobRepository;

    @Mock
    private JobAttemptRepository jobAttemptRepository;

    @Mock
    private JobEventRepository jobEventRepository;

    @Mock
    private OutboxService outboxService;

    @Mock
    private IdempotencyRecordRepository idempotencyRecordRepository;

    private RequestHashCalculator requestHashCalculator;
    private JobService jobService;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        requestHashCalculator = new RequestHashCalculator(new ObjectMapper());
        jobService = new JobService(
                jobRepository,
                jobAttemptRepository,
                jobEventRepository,
                outboxService,
                idempotencyRecordRepository,
                requestHashCalculator,
                new TaskMeshProperties(),
                new CurrentUserProvider(),
                TransactionOperations.withoutTransaction(),
                fixedClock
        );
    }

    @Test
    void createJobAppliesDefaultsAndRecordsCreatedEvent() {
        when(jobRepository.save(any(JobEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(jobEventRepository.save(any(JobEventEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        CreateJobRequest request = new CreateJobRequest(
                JobType.TEXT_PROCESSING,
                null,
                Map.of("text", "hello taskmesh"),
                null
        );

        JobResponse response = jobService.createJob(request);

        assertThat(response.id()).isNotNull();
        assertThat(response.type()).isEqualTo(JobType.TEXT_PROCESSING);
        assertThat(response.status()).isEqualTo(JobStatus.CREATED);
        assertThat(response.priority()).isEqualTo(JobPriority.MEDIUM);
        assertThat(response.maxAttempts()).isEqualTo(3);
        assertThat(response.createdAt()).isEqualTo(FIXED_NOW);
        assertThat(response.events()).hasSize(1);
        assertThat(response.events().getFirst().eventType()).isEqualTo("JOB_CREATED");

        ArgumentCaptor<JobEntity> jobCaptor = ArgumentCaptor.forClass(JobEntity.class);
        verify(jobRepository).save(jobCaptor.capture());
        assertThat(jobCaptor.getValue().getAttemptCount()).isZero();
        verify(outboxService).enqueueJobDispatch(any(JobEntity.class));
    }

    @Test
    void submitJobWithSameIdempotencyKeyAndPayloadReturnsExistingJob() {
        UUID existingJobId = UUID.randomUUID();
        Map<String, Object> payload = Map.of("text", "idempotent");
        JobEntity existingJob = new JobEntity(
                existingJobId, JobType.TEXT_PROCESSING, JobStatus.QUEUED, JobPriority.MEDIUM,
                payload, 3, "key-1", FIXED_NOW.minusSeconds(10)
        );
        String matchingHash = requestHashCalculator.hashCreateJobRequest(
                JobType.TEXT_PROCESSING, JobPriority.MEDIUM, 3, payload
        );
        IdempotencyRecordEntity record = new IdempotencyRecordEntity(
                UUID.randomUUID(), "anonymous", "key-1", matchingHash,
                existingJob, FIXED_NOW.minusSeconds(10), FIXED_NOW.plusSeconds(3600)
        );

        when(idempotencyRecordRepository.findByScopeKeyAndIdempotencyKey("anonymous", "key-1"))
                .thenReturn(Optional.of(record));
        when(jobEventRepository.findByJobIdOrderByCreatedAtAsc(existingJobId)).thenReturn(List.of());

        JobSubmissionResult result = jobService.submitJob(
                new CreateJobRequest(JobType.TEXT_PROCESSING, null, payload, null),
                "key-1"
        );

        assertThat(result.idempotentReplay()).isTrue();
        assertThat(result.job().id()).isEqualTo(existingJobId);
        verify(jobRepository, never()).save(any());
        verify(outboxService, never()).enqueueJobDispatch(any());
    }

    @Test
    void submitJobWithSameIdempotencyKeyAndDifferentPayloadThrowsConflict() {
        UUID existingJobId = UUID.randomUUID();
        JobEntity existingJob = new JobEntity(
                existingJobId, JobType.TEXT_PROCESSING, JobStatus.QUEUED, JobPriority.MEDIUM,
                Map.of("text", "first"), 3, "key-1", FIXED_NOW.minusSeconds(10)
        );
        String originalHash = requestHashCalculator.hashCreateJobRequest(
                JobType.TEXT_PROCESSING, JobPriority.MEDIUM, 3, Map.of("text", "first")
        );
        IdempotencyRecordEntity record = new IdempotencyRecordEntity(
                UUID.randomUUID(), "anonymous", "key-1", originalHash,
                existingJob, FIXED_NOW.minusSeconds(10), FIXED_NOW.plusSeconds(3600)
        );

        when(idempotencyRecordRepository.findByScopeKeyAndIdempotencyKey("anonymous", "key-1"))
                .thenReturn(Optional.of(record));

        assertThatThrownBy(() -> jobService.submitJob(
                new CreateJobRequest(JobType.TEXT_PROCESSING, null, Map.of("text", "changed"), null),
                "key-1"
        )).isInstanceOf(IdempotencyConflictException.class);
    }

    @Test
    void cancelJobTransitionsCreatedJobToCancelled() {
        UUID jobId = UUID.randomUUID();
        JobEntity job = new JobEntity(
                jobId,
                JobType.REPORT_GENERATION,
                JobStatus.CREATED,
                JobPriority.HIGH,
                Map.of("reportId", "r-1"),
                3,
                FIXED_NOW.minusSeconds(60)
        );
        when(jobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(jobRepository.save(any(JobEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(jobEventRepository.save(any(JobEventEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(jobEventRepository.findByJobIdOrderByCreatedAtAsc(jobId)).thenReturn(List.of(
                new JobEventEntity(UUID.randomUUID(), job, null, JobStatus.CREATED, "JOB_CREATED", "Created", FIXED_NOW.minusSeconds(60)),
                new JobEventEntity(UUID.randomUUID(), job, JobStatus.CREATED, JobStatus.CANCELLED, "JOB_CANCELLED", "Cancelled", FIXED_NOW)
        ));

        JobResponse response = jobService.cancelJob(jobId);

        assertThat(response.status()).isEqualTo(JobStatus.CANCELLED);
        assertThat(response.cancelledAt()).isEqualTo(FIXED_NOW);
        assertThat(response.events()).hasSize(2);
    }

    @Test
    void retryJobRejectsCompletedJobs() {
        UUID jobId = UUID.randomUUID();
        JobEntity completedJob = new JobEntity(
                jobId,
                JobType.TEXT_PROCESSING,
                JobStatus.COMPLETED,
                JobPriority.LOW,
                Map.of("text", "done"),
                3,
                FIXED_NOW
        );
        when(jobRepository.findById(jobId)).thenReturn(Optional.of(completedJob));

        assertThatThrownBy(() -> jobService.retryJob(jobId))
                .isInstanceOf(InvalidJobStateException.class)
                .hasMessageContaining("COMPLETED");
    }

    @Test
    void retryJobTransitionsDeadJobToQueued() {
        UUID jobId = UUID.randomUUID();
        JobEntity deadJob = new JobEntity(
                jobId,
                JobType.REPORT_GENERATION,
                JobStatus.DEAD,
                JobPriority.HIGH,
                Map.of("report", "daily"),
                3,
                FIXED_NOW.minusSeconds(30)
        );
        when(jobRepository.findById(jobId)).thenReturn(Optional.of(deadJob));
        when(jobRepository.save(any(JobEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(jobEventRepository.save(any(JobEventEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(jobEventRepository.findByJobIdOrderByCreatedAtAsc(jobId)).thenReturn(List.of(
                new JobEventEntity(UUID.randomUUID(), deadJob, JobStatus.DEAD, JobStatus.QUEUED, "JOB_RETRY_REQUESTED", "Retry", FIXED_NOW)
        ));

        JobResponse response = jobService.retryJob(jobId);

        assertThat(response.status()).isEqualTo(JobStatus.QUEUED);
        assertThat(response.events()).hasSize(1);
        assertThat(response.events().getFirst().toStatus()).isEqualTo(JobStatus.QUEUED);
        verify(outboxService).enqueueJobDispatch(deadJob);
    }

    @Test
    void getJobThrowsNotFoundWhenMissing() {
        UUID missingId = UUID.randomUUID();
        when(jobRepository.findById(missingId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> jobService.getJob(missingId))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining(missingId.toString());
    }
}
