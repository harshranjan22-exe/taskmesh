package com.taskmesh.job.repository;

import com.taskmesh.job.domain.JobEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface JobEventRepository extends JpaRepository<JobEventEntity, UUID> {

    List<JobEventEntity> findByJobIdOrderByCreatedAtAsc(UUID jobId);
}
