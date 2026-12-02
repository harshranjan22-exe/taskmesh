package com.taskmesh.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateApiKeyRequest(
        @NotBlank(message = "API key name is required")
        @Size(min = 2, max = 100, message = "API key name must be between 2 and 100 characters")
        String name
) {
}
