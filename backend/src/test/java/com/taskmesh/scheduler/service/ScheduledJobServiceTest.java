package com.taskmesh.scheduler.service;

import com.taskmesh.common.exception.InvalidJobStateException;
import com.taskmesh.common.exception.ResourceNotFoundException;
import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobType;
import com.taskmesh.scheduler.domain.ScheduledJobEntity;
import com.taskmesh.scheduler.domain.ScheduledJobStatus;
import com.taskmesh.scheduler.dto.CreateScheduledJobRequest;
import com.taskmesh.scheduler.dto.ScheduledJobResponse;
import com.taskmesh.scheduler.repository.ScheduledJobRepository;
import com.taskmesh.security.CurrentUserProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduledJobServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-02T10:00:00Z");

    @Mock
    private ScheduledJobRepository scheduledJobRepository;

    private ScheduledJobService scheduledJobService;

    @BeforeEach
    void setUp() {
        scheduledJobService = new ScheduledJobService(
                scheduledJobRepository,
                new CurrentUserProvider(),
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void createScheduledJobAppliesDefaults() {
        when(scheduledJobRepository.save(any(ScheduledJobEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        Instant runAt = FIXED_NOW.plusSeconds(60);

        ScheduledJobResponse response = scheduledJobService.createScheduledJob(
                new CreateScheduledJobRequest(JobType.TEXT_PROCESSING, null, Map.of("text", "later"), null, runAt)
        );

        assertThat(response.id()).isNotNull();
        assertThat(response.status()).isEqualTo(ScheduledJobStatus.SCHEDULED);
        assertThat(response.priority()).isEqualTo(JobPriority.MEDIUM);
        assertThat(response.maxAttempts()).isEqualTo(3);
        assertThat(response.scheduledFor()).isEqualTo(runAt);
    }

    @Test
    void cancelScheduledJobTransitionsScheduledToCancelled() {
        UUID id = UUID.randomUUID();
        ScheduledJobEntity entity = new ScheduledJobEntity(
                id, JobType.REPORT_GENERATION, JobPriority.HIGH, Map.of("title", "x"),
                3, FIXED_NOW.plusSeconds(120), FIXED_NOW.minusSeconds(10)
        );
        when(scheduledJobRepository.findById(id)).thenReturn(Optional.of(entity));
        when(scheduledJobRepository.save(any(ScheduledJobEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        ScheduledJobResponse response = scheduledJobService.cancelScheduledJob(id);

        assertThat(response.status()).isEqualTo(ScheduledJobStatus.CANCELLED);
        assertThat(response.cancelledAt()).isEqualTo(FIXED_NOW);
    }

    @Test
    void cancelTriggeredJobThrowsConflict() {
        UUID id = UUID.randomUUID();
        ScheduledJobEntity entity = new ScheduledJobEntity(
                id, JobType.REPORT_GENERATION, JobPriority.HIGH, Map.of("title", "x"),
                3, FIXED_NOW.minusSeconds(10), FIXED_NOW.minusSeconds(60)
        );
        entity.markTriggered(UUID.randomUUID(), FIXED_NOW.minusSeconds(5));
        when(scheduledJobRepository.findById(id)).thenReturn(Optional.of(entity));

        assertThatThrownBy(() -> scheduledJobService.cancelScheduledJob(id))
                .isInstanceOf(InvalidJobStateException.class);
    }

    @Test
    void getMissingScheduledJobThrowsNotFound() {
        UUID id = UUID.randomUUID();
        when(scheduledJobRepository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> scheduledJobService.getScheduledJob(id))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void createRecurringCronJobComputesInitialRunTime() {
        when(scheduledJobRepository.save(any(ScheduledJobEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        ScheduledJobResponse response = scheduledJobService.createScheduledJob(
                new CreateScheduledJobRequest(
                        JobType.REPORT_GENERATION,
                        JobPriority.HIGH,
                        Map.of("title", "Hourly Export"),
                        3,
                        null,
                        "0 0 * * * *"
                )
        );

        assertThat(response.cronExpression()).isEqualTo("0 0 * * * *");
        assertThat(response.scheduledFor()).isEqualTo(Instant.parse("2026-12-02T11:00:00Z"));
        assertThat(response.runCount()).isEqualTo(0L);
    }
}
