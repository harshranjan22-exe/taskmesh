package com.taskmesh.worker.handler;

import com.taskmesh.job.domain.JobType;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Maps each JobType to its corresponding JobHandler implementation.
 */
@Component
public class JobHandlerRegistry {

    private final Map<JobType, JobHandler> handlers = new EnumMap<>(JobType.class);

    public JobHandlerRegistry(List<JobHandler> registeredHandlers) {
        for (JobHandler handler : registeredHandlers) {
            handlers.put(handler.supportedType(), handler);
        }
    }

    public JobHandler getHandler(JobType type) {
        JobHandler handler = handlers.get(type);
        if (handler == null) {
            throw new IllegalStateException("No JobHandler registered for type: " + type);
        }
        return handler;
    }
}
