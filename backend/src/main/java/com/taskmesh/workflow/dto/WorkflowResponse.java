package com.taskmesh.workflow.dto;

import com.taskmesh.job.dto.JobSummaryResponse;
import com.taskmesh.workflow.domain.WorkflowEntity;
import com.taskmesh.workflow.domain.WorkflowStatus;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record WorkflowResponse(
        UUID id,
        String name,
        WorkflowStatus status,
        int totalSteps,
        int currentStepIndex,
        List<Map<String, Object>> steps,
        Map<String, Object> sharedContext,
        String errorMessage,
        Instant createdAt,
        Instant updatedAt,
        Instant completedAt,
        List<JobSummaryResponse> stepJobs
) {
    public static WorkflowResponse from(WorkflowEntity entity, List<JobSummaryResponse> stepJobs) {
        // Keep API payload compact by masking raw base64 blobs from sharedContext summary
        Map<String, Object> safeContext = new LinkedHashMap<>();
        if (entity.getSharedContext() != null) {
            entity.getSharedContext().forEach((k, v) -> {
                if (!"lastPdfBase64".equals(k) && !"lastOutputBase64".equals(k)) {
                    safeContext.put(k, v);
                }
            });
        }
        return new WorkflowResponse(
                entity.getId(),
                entity.getName(),
                entity.getStatus(),
                entity.getTotalSteps(),
                entity.getCurrentStepIndex(),
                entity.getSteps(),
                safeContext,
                entity.getErrorMessage(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                entity.getCompletedAt(),
                stepJobs
        );
    }
}
