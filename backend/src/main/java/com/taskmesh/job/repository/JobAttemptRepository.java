package com.taskmesh.job.repository;

import com.taskmesh.job.domain.JobAttemptEntity;
import com.taskmesh.job.domain.JobAttemptStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface JobAttemptRepository extends JpaRepository<JobAttemptEntity, UUID> {

    List<JobAttemptEntity> findByJobIdOrderByAttemptNumberAsc(UUID jobId);

    List<JobAttemptEntity> findByJobIdAndStatus(UUID jobId, JobAttemptStatus status);

    @Query("SELECT AVG(a.durationMs) FROM JobAttemptEntity a WHERE a.durationMs IS NOT NULL")
    Double findAverageDurationMs();

    @Query("SELECT AVG(a.durationMs) FROM JobAttemptEntity a WHERE a.durationMs IS NOT NULL AND a.job.userId = :userId")
    Double findAverageDurationMsByUserId(@Param("userId") UUID userId);
}
