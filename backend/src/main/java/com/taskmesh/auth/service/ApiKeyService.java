package com.taskmesh.auth.service;

import com.taskmesh.auth.domain.ApiKeyEntity;
import com.taskmesh.auth.domain.UserEntity;
import com.taskmesh.auth.dto.ApiKeyResponse;
import com.taskmesh.auth.dto.CreateApiKeyRequest;
import com.taskmesh.auth.dto.CreateApiKeyResponse;
import com.taskmesh.auth.repository.ApiKeyRepository;
import com.taskmesh.auth.repository.UserRepository;
import com.taskmesh.common.exception.ForbiddenOperationException;
import com.taskmesh.common.exception.ResourceNotFoundException;
import com.taskmesh.security.ApiKeyHashUtil;
import com.taskmesh.security.AuthenticatedPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/**
 * Generates, lists, and revokes hashed API keys without storing or logging raw secrets.
 */
@Service
public class ApiKeyService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final ApiKeyRepository apiKeyRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    public ApiKeyService(ApiKeyRepository apiKeyRepository, UserRepository userRepository, Clock clock) {
        this.apiKeyRepository = apiKeyRepository;
        this.userRepository = userRepository;
        this.clock = clock;
    }

    @Transactional
    public CreateApiKeyResponse createApiKey(AuthenticatedPrincipal principal, CreateApiKeyRequest request) {
        UserEntity user = userRepository.findById(principal.userId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + principal.userId()));

        String rawSecret = generateRawKey();
        String keyPrefix = rawSecret.substring(0, Math.min(12, rawSecret.length()));
        String keyHash = ApiKeyHashUtil.sha256Hex(rawSecret);

        ApiKeyEntity entity = new ApiKeyEntity(
                UUID.randomUUID(),
                user,
                request.name().trim(),
                keyPrefix,
                keyHash,
                clock.instant()
        );
        ApiKeyEntity saved = apiKeyRepository.save(entity);
        return new CreateApiKeyResponse(ApiKeyResponse.from(saved), rawSecret);
    }

    @Transactional(readOnly = true)
    public List<ApiKeyResponse> listApiKeys(AuthenticatedPrincipal principal) {
        return apiKeyRepository.findByUserIdOrderByCreatedAtDesc(principal.userId())
                .stream()
                .map(ApiKeyResponse::from)
                .toList();
    }

    @Transactional
    public ApiKeyResponse revokeApiKey(AuthenticatedPrincipal principal, UUID apiKeyId) {
        ApiKeyEntity entity = apiKeyRepository.findById(apiKeyId)
                .orElseThrow(() -> new ResourceNotFoundException("API key not found: " + apiKeyId));

        if (!principal.isAdmin() && !entity.getUser().getId().equals(principal.userId())) {
            throw new ForbiddenOperationException("You cannot revoke another user's API key");
        }

        if (!entity.isRevoked()) {
            entity.revoke(clock.instant());
            entity = apiKeyRepository.save(entity);
        }
        return ApiKeyResponse.from(entity);
    }

    private String generateRawKey() {
        byte[] randomBytes = new byte[24];
        SECURE_RANDOM.nextBytes(randomBytes);
        return "tm_" + Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }
}
