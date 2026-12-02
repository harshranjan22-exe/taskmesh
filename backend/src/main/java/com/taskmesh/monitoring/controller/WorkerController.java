package com.taskmesh.monitoring.controller;

import com.taskmesh.monitoring.dto.WorkerResponse;
import com.taskmesh.monitoring.service.WorkerQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/workers")
@Tag(name = "Workers", description = "Monitor worker processes, heartbeats, and execution counts")
public class WorkerController {

    private final WorkerQueryService workerQueryService;

    public WorkerController(WorkerQueryService workerQueryService) {
        this.workerQueryService = workerQueryService;
    }

    @GetMapping
    @Operation(summary = "List all registered worker instances ordered by latest heartbeat")
    public ResponseEntity<List<WorkerResponse>> listWorkers() {
        return ResponseEntity.ok(workerQueryService.listWorkers());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Retrieve details and health status for a single worker")
    public ResponseEntity<WorkerResponse> getWorker(@PathVariable String id) {
        return ResponseEntity.ok(workerQueryService.getWorker(id));
    }
}
