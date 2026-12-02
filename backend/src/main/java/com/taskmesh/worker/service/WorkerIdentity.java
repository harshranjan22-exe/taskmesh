package com.taskmesh.worker.service;

import com.taskmesh.common.config.TaskMeshProperties;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.util.UUID;

/**
 * Identifies this running worker instance across logs, leases, and attempt records.
 */
@Component
public class WorkerIdentity {

    private final String workerId;
    private final String hostName;

    public WorkerIdentity(TaskMeshProperties properties) {
        this.hostName = resolveHostName();
        String configuredId = properties.getWorker().getId();
        if (configuredId != null && !configuredId.isBlank()) {
            this.workerId = configuredId.trim();
        } else {
            this.workerId = "worker-" + hostName + "-" + UUID.randomUUID().toString().substring(0, 8);
        }
    }

    public String getWorkerId() {
        return workerId;
    }

    public String getHostName() {
        return hostName;
    }

    private String resolveHostName() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception ex) {
            return "local";
        }
    }
}
