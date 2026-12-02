package com.taskmesh.scheduler.controller;

import com.taskmesh.job.dto.PageResponse;
import com.taskmesh.scheduler.domain.ScheduledJobStatus;
import com.taskmesh.scheduler.dto.CreateScheduledJobRequest;
import com.taskmesh.scheduler.dto.ScheduledJobResponse;
import com.taskmesh.scheduler.service.ScheduledJobService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/scheduled-jobs")
@Validated
@Tag(name = "Scheduled Jobs", description = "Create, inspect, and cancel one-time scheduled jobs")
public class ScheduledJobController {

    private final ScheduledJobService scheduledJobService;

    public ScheduledJobController(ScheduledJobService scheduledJobService) {
        this.scheduledJobService = scheduledJobService;
    }

    @PostMapping
    @Operation(summary = "Schedule a one-time job for future execution")
    public ResponseEntity<ScheduledJobResponse> createScheduledJob(
            @Valid @RequestBody CreateScheduledJobRequest request
    ) {
        ScheduledJobResponse created = scheduledJobService.createScheduledJob(request);
        URI location = ServletUriComponentsBuilder
                .fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping
    @Operation(summary = "List scheduled jobs with optional status filter and pagination")
    public ResponseEntity<PageResponse<ScheduledJobResponse>> listScheduledJobs(
            @RequestParam(required = false) ScheduledJobStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.ASC, "scheduledFor"));
        return ResponseEntity.ok(scheduledJobService.listScheduledJobs(status, pageable));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Retrieve a scheduled job by ID")
    public ResponseEntity<ScheduledJobResponse> getScheduledJob(@PathVariable UUID id) {
        return ResponseEntity.ok(scheduledJobService.getScheduledJob(id));
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel an eligible scheduled job before it triggers")
    public ResponseEntity<ScheduledJobResponse> cancelScheduledJob(@PathVariable UUID id) {
        return ResponseEntity.ok(scheduledJobService.cancelScheduledJob(id));
    }
}
