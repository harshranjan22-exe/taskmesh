package com.taskmesh.monitoring.service;

import com.taskmesh.common.exception.ResourceNotFoundException;
import com.taskmesh.monitoring.dto.WorkerResponse;
import com.taskmesh.worker.repository.WorkerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Read-only query service for worker health and heartbeat inspection.
 */
@Service
public class WorkerQueryService {

    private final WorkerRepository workerRepository;

    public WorkerQueryService(WorkerRepository workerRepository) {
        this.workerRepository = workerRepository;
    }

    @Transactional(readOnly = true)
    public List<WorkerResponse> listWorkers() {
        return workerRepository.findAllByOrderByLastHeartbeatAtDesc()
                .stream()
                .map(WorkerResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public WorkerResponse getWorker(String id) {
        return workerRepository.findById(id)
                .map(WorkerResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Worker not found: " + id));
    }
}
