package com.taskmesh.workflow.service;

import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobStatus;
import com.taskmesh.job.domain.JobType;
import com.taskmesh.job.repository.JobEventRepository;
import com.taskmesh.job.repository.JobRepository;
import com.taskmesh.outbox.service.OutboxService;
import com.taskmesh.security.CurrentUserProvider;
import com.taskmesh.workflow.domain.WorkflowEntity;
import com.taskmesh.workflow.domain.WorkflowStatus;
import com.taskmesh.workflow.dto.CreateWorkflowRequest;
import com.taskmesh.workflow.dto.WorkflowResponse;
import com.taskmesh.workflow.dto.WorkflowStepRequest;
import com.taskmesh.workflow.repository.WorkflowRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkflowServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-02T12:00:00Z");

    @Mock
    private WorkflowRepository workflowRepository;
    @Mock
    private JobRepository jobRepository;
    @Mock
    private JobEventRepository jobEventRepository;
    @Mock
    private OutboxService outboxService;

    private WorkflowService workflowService;

    @BeforeEach
    void setUp() {
        workflowService = new WorkflowService(
                workflowRepository,
                jobRepository,
                jobEventRepository,
                outboxService,
                new CurrentUserProvider(),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void createWorkflowStartsFirstStepAndAdvanceChainsSecondStep() {
        when(workflowRepository.save(any(WorkflowEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(jobRepository.save(any(JobEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        WorkflowResponse created = workflowService.createWorkflow(new CreateWorkflowRequest(
                "Clean & Build PDF",
                List.of(
                        new WorkflowStepRequest("Clean CSV", JobType.DATA_CLEANING, JobPriority.HIGH,
                                Map.of("csvText", "name,amount\nAlice,100"), true),
                        new WorkflowStepRequest("Build PDF", JobType.PDF_GENERATION, JobPriority.HIGH,
                                Map.of("title", "Cleaned Report"), true)
                )
        ));

        assertThat(created.status()).isEqualTo(WorkflowStatus.RUNNING);
        assertThat(created.totalSteps()).isEqualTo(2);
        assertThat(created.stepJobs()).hasSize(1);
        assertThat(created.stepJobs().get(0).type()).isEqualTo(JobType.DATA_CLEANING);

        WorkflowEntity stored = new WorkflowEntity(
                created.id(),
                null,
                "Clean & Build PDF",
                created.steps(),
                Map.of(),
                NOW
        );
        JobEntity step0 = new JobEntity(
                created.stepJobs().get(0).id(),
                JobType.DATA_CLEANING,
                JobStatus.COMPLETED,
                JobPriority.HIGH,
                Map.of("csvText", "name,amount\nAlice,100"),
                3,
                NOW
        );
        step0.assignWorkflow(created.id(), 0);

        when(workflowRepository.findByIdForUpdate(created.id())).thenReturn(Optional.of(stored));

        workflowService.advanceOnStepCompleted(step0, Map.of(
                "rowsClean", 1,
                "qualityScorePct", 100.0,
                "csvContent", "name,amount\nAlice,100"
        ), NOW.plusSeconds(2));

        ArgumentCaptor<JobEntity> jobCaptor = ArgumentCaptor.forClass(JobEntity.class);
        verify(jobRepository, org.mockito.Mockito.times(2)).save(jobCaptor.capture());
        JobEntity step1 = jobCaptor.getAllValues().get(1);
        assertThat(step1.getType()).isEqualTo(JobType.PDF_GENERATION);
        assertThat(step1.getWorkflowStepIndex()).isEqualTo(1);
        assertThat(step1.getPayload().get("sections")).isNotNull();
    }
}
