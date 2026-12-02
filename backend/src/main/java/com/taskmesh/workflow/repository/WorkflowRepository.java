package com.taskmesh.workflow.repository;

import com.taskmesh.workflow.domain.WorkflowEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface WorkflowRepository extends JpaRepository<WorkflowEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM WorkflowEntity w WHERE w.id = :id")
    Optional<WorkflowEntity> findByIdForUpdate(@Param("id") UUID id);

    Page<WorkflowEntity> findByUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);

    Page<WorkflowEntity> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
