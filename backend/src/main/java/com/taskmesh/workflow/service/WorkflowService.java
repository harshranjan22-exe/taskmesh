package com.taskmesh.workflow.service;

import com.taskmesh.common.exception.ForbiddenOperationException;
import com.taskmesh.common.exception.ResourceNotFoundException;
import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobEventEntity;
import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobStatus;
import com.taskmesh.job.domain.JobType;
import com.taskmesh.job.dto.JobSummaryResponse;
import com.taskmesh.job.dto.PageResponse;
import com.taskmesh.job.repository.JobEventRepository;
import com.taskmesh.job.repository.JobRepository;
import com.taskmesh.monitoring.realtime.JobRealtimePublisher;
import com.taskmesh.outbox.service.OutboxService;
import com.taskmesh.security.AuthenticatedPrincipal;
import com.taskmesh.security.CurrentUserProvider;
import com.taskmesh.workflow.domain.WorkflowEntity;
import com.taskmesh.workflow.domain.WorkflowStatus;
import com.taskmesh.workflow.dto.CreateWorkflowRequest;
import com.taskmesh.workflow.dto.WorkflowResponse;
import com.taskmesh.workflow.dto.WorkflowStepRequest;
import com.taskmesh.workflow.repository.WorkflowRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Orchestrates durable multi-step workflows where each completed step automatically
 * passes context to and dispatches the next step via PostgreSQL + Outbox + RabbitMQ.
 */
@Service
public class WorkflowService {

    private static final Logger log = LoggerFactory.getLogger(WorkflowService.class);
    private static final int DEFAULT_MAX_ATTEMPTS = 3;

    private final WorkflowRepository workflowRepository;
    private final JobRepository jobRepository;
    private final JobEventRepository jobEventRepository;
    private final OutboxService outboxService;
    private final CurrentUserProvider currentUserProvider;
    private final Clock clock;
    private JobRealtimePublisher realtimePublisher;

    public WorkflowService(
            WorkflowRepository workflowRepository,
            JobRepository jobRepository,
            JobEventRepository jobEventRepository,
            OutboxService outboxService,
            CurrentUserProvider currentUserProvider,
            Clock clock
    ) {
        this.workflowRepository = workflowRepository;
        this.jobRepository = jobRepository;
        this.jobEventRepository = jobEventRepository;
        this.outboxService = outboxService;
        this.currentUserProvider = currentUserProvider;
        this.clock = clock;
    }

    @Autowired(required = false)
    public void setRealtimePublisher(JobRealtimePublisher realtimePublisher) {
        this.realtimePublisher = realtimePublisher;
    }

    @Transactional
    public WorkflowResponse createWorkflow(CreateWorkflowRequest request) {
        Instant now = clock.instant();
        AuthenticatedPrincipal principal = currentUserProvider.getCurrentPrincipal().orElse(null);
        UUID ownerUserId = principal != null ? principal.userId() : null;

        List<Map<String, Object>> stepDefs = new ArrayList<>();
        for (int i = 0; i < request.steps().size(); i++) {
            WorkflowStepRequest step = request.steps().get(i);
            Map<String, Object> def = new LinkedHashMap<>();
            def.put("stepIndex", i);
            def.put("name", step.name() != null && !step.name().isBlank() ? step.name().trim() : step.type().name());
            def.put("type", step.type().name());
            def.put("priority", (step.priority() != null ? step.priority() : JobPriority.MEDIUM).name());
            def.put("payload", new LinkedHashMap<>(step.payload()));
            def.put("passPreviousOutput", !Boolean.FALSE.equals(step.passPreviousOutput()));
            stepDefs.add(def);
        }

        UUID workflowId = UUID.randomUUID();
        WorkflowEntity workflow = new WorkflowEntity(
                workflowId,
                ownerUserId,
                request.name().trim(),
                stepDefs,
                new LinkedHashMap<>(),
                now
        );
        workflowRepository.save(workflow);

        JobEntity firstJob = enqueueStepJob(workflow, stepDefs.get(0), 0, now);

        if (realtimePublisher != null) {
            realtimePublisher.publishWorkflowUpdate(workflowId, ownerUserId, WorkflowStatus.RUNNING.name(),
                    "Started workflow '" + workflow.getName() + "' (Step 1/" + workflow.getTotalSteps() + ")");
            realtimePublisher.publishJobUpdate(firstJob, "Workflow step #1 queued");
        }

        return WorkflowResponse.from(workflow, List.of(JobSummaryResponse.from(firstJob)));
    }

    @Transactional(readOnly = true)
    public WorkflowResponse getWorkflow(UUID id) {
        WorkflowEntity entity = findAuthorizedOrThrow(id);
        List<JobSummaryResponse> jobs = jobRepository.findByWorkflowIdOrderByWorkflowStepIndexAsc(id).stream()
                .map(JobSummaryResponse::from)
                .toList();
        return WorkflowResponse.from(entity, jobs);
    }

    @Transactional(readOnly = true)
    public PageResponse<WorkflowResponse> listWorkflows(Pageable pageable) {
        AuthenticatedPrincipal principal = currentUserProvider.getCurrentPrincipal().orElse(null);
        Page<WorkflowEntity> page;
        if (principal != null && !principal.isAdmin()) {
            page = workflowRepository.findByUserIdOrderByCreatedAtDesc(principal.userId(), pageable);
        } else {
            page = workflowRepository.findAllByOrderByCreatedAtDesc(pageable);
        }
        return PageResponse.from(page.map(w -> WorkflowResponse.from(
                w,
                jobRepository.findByWorkflowIdOrderByWorkflowStepIndexAsc(w.getId()).stream()
                        .map(JobSummaryResponse::from)
                        .toList()
        )));
    }

    /**
     * Called atomically inside JobExecutionService.recordSuccess() when a workflow step completes.
     */
    public void advanceOnStepCompleted(JobEntity completedJob, Map<String, Object> result, Instant now) {
        UUID workflowId = completedJob.getWorkflowId();
        Integer stepIdx = completedJob.getWorkflowStepIndex();
        if (workflowId == null || stepIdx == null) {
            return;
        }

        WorkflowEntity workflow = workflowRepository.findByIdForUpdate(workflowId).orElse(null);
        if (workflow == null || workflow.getStatus() != WorkflowStatus.RUNNING) {
            return;
        }

        Map<String, Object> context = new LinkedHashMap<>();
        if (workflow.getSharedContext() != null) {
            context.putAll(workflow.getSharedContext());
        }
        mergeResultIntoContext(context, completedJob, result);
        workflow.updateSharedContext(context, now);

        int nextIndex = stepIdx + 1;
        if (nextIndex >= workflow.getTotalSteps()) {
            workflow.markCompleted(now);
            workflowRepository.save(workflow);
            log.info("Workflow {} ('{}') completed all {} steps", workflowId, workflow.getName(), workflow.getTotalSteps());
            if (realtimePublisher != null) {
                realtimePublisher.publishWorkflowUpdate(workflowId, workflow.getUserId(), WorkflowStatus.COMPLETED.name(),
                        "Workflow completed all " + workflow.getTotalSteps() + " steps");
            }
            return;
        }

        Map<String, Object> nextStepDef = workflow.getSteps().get(nextIndex);
        Map<String, Object> enrichedStepDef = enrichStepPayload(nextStepDef, context, workflow);
        JobEntity nextJob = enqueueStepJob(workflow, enrichedStepDef, nextIndex, now);
        workflow.advanceToStep(nextIndex, now);
        workflowRepository.save(workflow);

        log.info("Workflow {} advanced from step {} to step {} (job {})",
                workflowId, stepIdx + 1, nextIndex + 1, nextJob.getId());
        if (realtimePublisher != null) {
            realtimePublisher.publishWorkflowUpdate(workflowId, workflow.getUserId(), WorkflowStatus.RUNNING.name(),
                    "Started step " + (nextIndex + 1) + "/" + workflow.getTotalSteps());
            realtimePublisher.publishJobUpdate(nextJob, "Workflow step #" + (nextIndex + 1) + " created");
        }
    }

    public void failOnStepDead(JobEntity deadJob, String errorMessage, Instant now) {
        UUID workflowId = deadJob.getWorkflowId();
        if (workflowId == null) {
            return;
        }
        WorkflowEntity workflow = workflowRepository.findByIdForUpdate(workflowId).orElse(null);
        if (workflow == null || workflow.getStatus() != WorkflowStatus.RUNNING) {
            return;
        }
        String reason = "Step #" + ((deadJob.getWorkflowStepIndex() != null ? deadJob.getWorkflowStepIndex() : 0) + 1)
                + " (" + deadJob.getType() + ") failed: " + errorMessage;
        workflow.markFailed(reason, now);
        workflowRepository.save(workflow);

        if (realtimePublisher != null) {
            realtimePublisher.publishWorkflowUpdate(workflowId, workflow.getUserId(), WorkflowStatus.FAILED.name(), reason);
        }
    }

    private JobEntity enqueueStepJob(WorkflowEntity workflow, Map<String, Object> stepDef, int stepIndex, Instant now) {
        JobType type = JobType.valueOf(String.valueOf(stepDef.get("type")));
        JobPriority priority = JobPriority.valueOf(String.valueOf(stepDef.getOrDefault("priority", "MEDIUM")));
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = stepDef.get("payload") instanceof Map<?, ?> m
                ? new LinkedHashMap<>((Map<String, Object>) m)
                : new LinkedHashMap<>();

        JobEntity job = new JobEntity(
                UUID.randomUUID(),
                type,
                JobStatus.CREATED,
                priority,
                payload,
                DEFAULT_MAX_ATTEMPTS,
                null,
                workflow.getUserId(),
                now
        );
        job.assignWorkflow(workflow.getId(), stepIndex);
        JobEntity saved = jobRepository.save(job);
        jobEventRepository.save(new JobEventEntity(
                UUID.randomUUID(),
                saved,
                null,
                JobStatus.CREATED,
                "JOB_CREATED",
                "Workflow '" + workflow.getName() + "' step " + (stepIndex + 1) + "/" + workflow.getTotalSteps(),
                now
        ));
        outboxService.enqueueJobDispatch(saved);
        return saved;
    }

    private void mergeResultIntoContext(Map<String, Object> context, JobEntity completedJob, Map<String, Object> result) {
        context.put("lastCompletedJobId", completedJob.getId().toString());
        context.put("lastCompletedStepType", completedJob.getType().name());
        if (result == null) {
            return;
        }
        if (result.get("csvContent") instanceof String csv) {
            context.put("lastCsvContent", csv);
        }
        if (result.get("pdfBase64") instanceof String pdf) {
            context.put("lastPdfBase64", pdf);
            context.put("lastPdfFileName", result.getOrDefault("fileName", "workflow-report.pdf"));
        }
        if (result.get("metrics") != null) {
            context.put("lastMetrics", result.get("metrics"));
        }
        if (result.get("summary") instanceof String summary) {
            context.put("lastSummary", summary);
        }
        if (result.get("totalAmount") != null) {
            context.put("lastTotalAmount", result.get("totalAmount"));
        }
        if (result.get("rowsClean") != null) {
            context.put("lastRowsClean", result.get("rowsClean"));
        }
        if (result.get("qualityScorePct") != null) {
            context.put("lastQualityScorePct", result.get("qualityScorePct"));
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> enrichStepPayload(
            Map<String, Object> stepDef,
            Map<String, Object> context,
            WorkflowEntity workflow
    ) {
        if (Boolean.FALSE.equals(stepDef.get("passPreviousOutput"))) {
            return stepDef;
        }
        JobType type = JobType.valueOf(String.valueOf(stepDef.get("type")));
        Map<String, Object> payload = stepDef.get("payload") instanceof Map<?, ?> m
                ? new LinkedHashMap<>((Map<String, Object>) m)
                : new LinkedHashMap<>();

        switch (type) {
            case REPORT_GENERATION -> {
                if (!payload.containsKey("csvText") && !payload.containsKey("records") && context.get("lastCsvContent") instanceof String csv) {
                    payload.put("csvText", csv);
                }
            }
            case PDF_GENERATION -> {
                if (!payload.containsKey("sections") && !payload.containsKey("items")
                        && (context.get("lastMetrics") != null
                        || context.get("lastSummary") != null
                        || context.get("lastRowsClean") != null)) {
                    List<Map<String, Object>> sections = new ArrayList<>();
                    if (context.get("lastSummary") instanceof String summary) {
                        sections.add(Map.of("heading", "Executive Summary", "body", summary));
                    }
                    if (context.get("lastMetrics") != null) {
                        sections.add(Map.of("heading", "Pipeline Analytics Metrics", "body", String.valueOf(context.get("lastMetrics"))));
                    }
                    if (context.get("lastRowsClean") != null) {
                        sections.add(Map.of("heading", "Data Quality", "body",
                                "Clean rows: " + context.get("lastRowsClean")
                                        + " (Quality Yield: " + context.getOrDefault("lastQualityScorePct", "100") + "%)"));
                    }
                    payload.put("sections", sections);
                }
            }
            case EMAIL_NOTIFICATION -> {
                if (!payload.containsKey("attachmentBase64") && context.get("lastPdfBase64") instanceof String pdf) {
                    payload.put("attachmentBase64", pdf);
                    payload.put("attachmentFilename", context.getOrDefault("lastPdfFileName", "report.pdf"));
                }
                if (!payload.containsKey("body") && context.get("lastSummary") instanceof String summary) {
                    payload.put("body", "Workflow '" + workflow.getName() + "' completed.\n\nSummary:\n" + summary);
                }
            }
            case WEBHOOK_DELIVERY -> {
                Map<String, Object> body = payload.get("body") instanceof Map<?, ?> bm
                        ? new LinkedHashMap<>((Map<String, Object>) bm)
                        : new LinkedHashMap<>();
                body.putIfAbsent("event", "workflow.step_triggered");
                body.put("workflowId", workflow.getId().toString());
                body.put("workflowName", workflow.getName());
                if (context.get("lastMetrics") != null) {
                    body.putIfAbsent("metrics", context.get("lastMetrics"));
                }
                if (context.get("lastTotalAmount") != null) {
                    body.putIfAbsent("totalAmount", context.get("lastTotalAmount"));
                }
                payload.put("body", body);
            }
            default -> {
            }
        }

        Map<String, Object> copy = new LinkedHashMap<>(stepDef);
        copy.put("payload", payload);
        return copy;
    }

    private WorkflowEntity findAuthorizedOrThrow(UUID id) {
        WorkflowEntity entity = workflowRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Workflow not found: " + id));
        AuthenticatedPrincipal principal = currentUserProvider.getCurrentPrincipal().orElse(null);
        if (principal != null && !principal.isAdmin() && !principal.userId().equals(entity.getUserId())) {
            throw new ForbiddenOperationException("You do not have permission to access workflow " + id);
        }
        return entity;
    }
}
