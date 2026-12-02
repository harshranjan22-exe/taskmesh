package com.taskmesh.auth.controller;

import com.taskmesh.auth.dto.ApiKeyResponse;
import com.taskmesh.auth.dto.CreateApiKeyRequest;
import com.taskmesh.auth.dto.CreateApiKeyResponse;
import com.taskmesh.auth.service.ApiKeyService;
import com.taskmesh.security.AuthenticatedPrincipal;
import com.taskmesh.security.CurrentUserProvider;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/api-keys")
@Tag(name = "API Keys", description = "Create, list, and revoke programmatic API keys")
public class ApiKeyController {

    private final ApiKeyService apiKeyService;
    private final CurrentUserProvider currentUserProvider;

    public ApiKeyController(ApiKeyService apiKeyService, CurrentUserProvider currentUserProvider) {
        this.apiKeyService = apiKeyService;
        this.currentUserProvider = currentUserProvider;
    }

    @PostMapping
    @Operation(summary = "Create a new API key (raw secret is returned once)")
    public ResponseEntity<CreateApiKeyResponse> createApiKey(@Valid @RequestBody CreateApiKeyRequest request) {
        AuthenticatedPrincipal principal = currentUserProvider.requireCurrentPrincipal();
        return ResponseEntity.status(HttpStatus.CREATED).body(apiKeyService.createApiKey(principal, request));
    }

    @GetMapping
    @Operation(summary = "List the authenticated user's API keys")
    public ResponseEntity<List<ApiKeyResponse>> listApiKeys() {
        AuthenticatedPrincipal principal = currentUserProvider.requireCurrentPrincipal();
        return ResponseEntity.ok(apiKeyService.listApiKeys(principal));
    }

    @PostMapping("/{id}/revoke")
    @Operation(summary = "Revoke an API key")
    public ResponseEntity<ApiKeyResponse> revokeApiKey(@PathVariable UUID id) {
        AuthenticatedPrincipal principal = currentUserProvider.requireCurrentPrincipal();
        return ResponseEntity.ok(apiKeyService.revokeApiKey(principal, id));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Revoke an API key")
    public ResponseEntity<ApiKeyResponse> deleteApiKey(@PathVariable UUID id) {
        AuthenticatedPrincipal principal = currentUserProvider.requireCurrentPrincipal();
        return ResponseEntity.ok(apiKeyService.revokeApiKey(principal, id));
    }
}
