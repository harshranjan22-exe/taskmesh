package com.taskmesh.job.repository;

import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JobRepository extends JpaRepository<JobEntity, UUID>, JpaSpecificationExecutor<JobEntity> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT j FROM JobEntity j WHERE j.id = :id")
    Optional<JobEntity> findByIdForUpdate(@Param("id") UUID id);

    @Query(value = """
            SELECT * FROM jobs
            WHERE status = 'RETRY_WAIT'
              AND next_retry_at <= :now
            ORDER BY next_retry_at ASC
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<JobEntity> claimDueRetryJobs(@Param("now") Instant now, @Param("batchSize") int batchSize);

    @Query(value = """
            SELECT * FROM jobs
            WHERE status = 'PROCESSING'
              AND lease_expires_at IS NOT NULL
              AND lease_expires_at <= :now
            ORDER BY lease_expires_at ASC
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<JobEntity> claimExpiredLeaseJobs(@Param("now") Instant now, @Param("batchSize") int batchSize);

    long countByStatus(JobStatus status);

    long countByStatusIn(List<JobStatus> statuses);

    long countByStatusAndCompletedAtGreaterThanEqual(JobStatus status, Instant since);

    List<JobEntity> findTop10ByOrderByCreatedAtDesc();

    long countByUserId(UUID userId);

    long countByUserIdAndStatus(UUID userId, JobStatus status);

    long countByUserIdAndStatusIn(UUID userId, List<JobStatus> statuses);

    long countByUserIdAndStatusAndCompletedAtGreaterThanEqual(UUID userId, JobStatus status, Instant since);

    List<JobEntity> findTop10ByUserIdOrderByCreatedAtDesc(UUID userId);

    List<JobEntity> findByWorkflowIdOrderByWorkflowStepIndexAsc(UUID workflowId);

    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE JobEntity j
            SET j.status = :newStatus, j.updatedAt = :now
            WHERE j.id = :id AND j.status = :expectedStatus
            """)
    int transitionStatusIfExpected(
            @Param("id") UUID id,
            @Param("expectedStatus") JobStatus expectedStatus,
            @Param("newStatus") JobStatus newStatus,
            @Param("now") Instant now
    );
}
