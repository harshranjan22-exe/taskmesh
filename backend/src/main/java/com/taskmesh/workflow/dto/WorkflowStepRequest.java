package com.taskmesh.workflow.dto;

import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobType;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.Map;

public record WorkflowStepRequest(
        String name,
        @NotNull(message = "Step job type is required")
        JobType type,
        JobPriority priority,
        @NotNull(message = "Step payload is required")
        @NotEmpty(message = "Step payload must not be empty")
        Map<String, Object> payload,
        Boolean passPreviousOutput
) {
}
