package com.taskmesh.workflow.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateWorkflowRequest(
        @NotBlank(message = "Workflow name is required")
        @Size(max = 150, message = "Workflow name must not exceed 150 characters")
        String name,

        @NotEmpty(message = "At least one workflow step is required")
        @Size(min = 1, max = 20, message = "Workflow must have between 1 and 20 steps")
        List<@Valid WorkflowStepRequest> steps
) {
}
