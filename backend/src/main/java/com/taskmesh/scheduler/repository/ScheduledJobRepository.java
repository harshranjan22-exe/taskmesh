package com.taskmesh.scheduler.repository;

import com.taskmesh.scheduler.domain.ScheduledJobEntity;
import com.taskmesh.scheduler.domain.ScheduledJobStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface ScheduledJobRepository extends JpaRepository<ScheduledJobEntity, UUID> {

    Page<ScheduledJobEntity> findByStatus(ScheduledJobStatus status, Pageable pageable);

    Page<ScheduledJobEntity> findByUserId(UUID userId, Pageable pageable);

    Page<ScheduledJobEntity> findByUserIdAndStatus(UUID userId, ScheduledJobStatus status, Pageable pageable);

    @Query(value = """
            SELECT * FROM scheduled_jobs
            WHERE status = 'SCHEDULED'
              AND scheduled_for <= :now
            ORDER BY scheduled_for ASC
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<ScheduledJobEntity> claimDueScheduledJobs(@Param("now") Instant now, @Param("batchSize") int batchSize);
}
