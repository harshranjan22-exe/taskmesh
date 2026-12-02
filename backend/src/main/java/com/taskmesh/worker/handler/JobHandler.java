package com.taskmesh.worker.handler;

import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobType;

import java.util.Map;

/**
 * Contract for background job execution handlers.
 */
public interface JobHandler {

    JobType supportedType();

    Map<String, Object> execute(JobEntity job) throws Exception;
}
