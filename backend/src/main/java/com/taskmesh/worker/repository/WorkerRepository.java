package com.taskmesh.worker.repository;

import com.taskmesh.worker.domain.WorkerEntity;
import com.taskmesh.worker.domain.WorkerStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface WorkerRepository extends JpaRepository<WorkerEntity, String> {

    List<WorkerEntity> findAllByOrderByLastHeartbeatAtDesc();

    long countByStatus(WorkerStatus status);

    List<WorkerEntity> findByStatusAndLastHeartbeatAtBefore(WorkerStatus status, Instant cutoff);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            INSERT INTO workers (
                id, hostname, status, concurrency, active_jobs,
                processed_count, failed_count, last_heartbeat_at, started_at, stopped_at, updated_at
            )
            VALUES (
                :id, :hostname, 'UP', :concurrency, :activeJobs,
                :processedDelta, :failedDelta, :now, :now, NULL, :now
            )
            ON CONFLICT (id) DO UPDATE SET
                hostname = EXCLUDED.hostname,
                status = 'UP',
                concurrency = EXCLUDED.concurrency,
                active_jobs = EXCLUDED.active_jobs,
                processed_count = workers.processed_count + EXCLUDED.processed_count,
                failed_count = workers.failed_count + EXCLUDED.failed_count,
                last_heartbeat_at = EXCLUDED.last_heartbeat_at,
                stopped_at = NULL,
                updated_at = EXCLUDED.updated_at
            """, nativeQuery = true)
    void upsertHeartbeat(
            @Param("id") String id,
            @Param("hostname") String hostname,
            @Param("concurrency") int concurrency,
            @Param("activeJobs") int activeJobs,
            @Param("processedDelta") long processedDelta,
            @Param("failedDelta") long failedDelta,
            @Param("now") Instant now
    );
}
