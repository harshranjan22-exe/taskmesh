package com.taskmesh.auth.repository;

import com.taskmesh.auth.domain.ApiKeyEntity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApiKeyRepository extends JpaRepository<ApiKeyEntity, UUID> {

    @EntityGraph(attributePaths = "user")
    Optional<ApiKeyEntity> findByKeyHashAndRevokedFalse(String keyHash);

    List<ApiKeyEntity> findByUserIdOrderByCreatedAtDesc(UUID userId);
}
