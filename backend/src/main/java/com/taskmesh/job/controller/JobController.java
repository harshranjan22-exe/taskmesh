package com.taskmesh.job.controller;

import com.taskmesh.common.exception.InvalidJobStateException;
import com.taskmesh.common.exception.ResourceNotFoundException;
import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobStatus;
import com.taskmesh.job.domain.JobType;
import com.taskmesh.job.dto.CreateJobRequest;
import com.taskmesh.job.dto.JobAttemptResponse;
import com.taskmesh.job.dto.JobResponse;
import com.taskmesh.job.dto.JobSubmissionResult;
import com.taskmesh.job.dto.JobSummaryResponse;
import com.taskmesh.job.dto.PageResponse;
import com.taskmesh.job.service.JobService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/jobs")
@Validated
@Tag(name = "Jobs", description = "Submit, inspect, filter, retry, and cancel background jobs")
public class JobController {

    private final JobService jobService;

    public JobController(JobService jobService) {
        this.jobService = jobService;
    }

    @PostMapping
    @Operation(summary = "Submit a new background job (supports Idempotency-Key header)")
    public ResponseEntity<JobResponse> createJob(
            @Parameter(description = "Optional idempotency key to prevent duplicate job creation")
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateJobRequest request
    ) {
        JobSubmissionResult result = jobService.submitJob(request, idempotencyKey);
        if (result.idempotentReplay()) {
            return ResponseEntity.ok()
                    .header("X-Idempotency-Replay", "true")
                    .body(result.job());
        }

        URI location = ServletUriComponentsBuilder
                .fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(result.job().id())
                .toUri();
        return ResponseEntity.created(location).body(result.job());
    }

    @GetMapping
    @Operation(summary = "List jobs with optional status, priority, type, search filters, and pagination")
    public ResponseEntity<PageResponse<JobSummaryResponse>> listJobs(
            @RequestParam(required = false) JobStatus status,
            @RequestParam(required = false) JobPriority priority,
            @RequestParam(required = false) JobType type,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        if (type == null && (search == null || search.isBlank())) {
            return ResponseEntity.ok(jobService.listJobs(status, priority, pageable));
        }
        return ResponseEntity.ok(jobService.listJobs(status, priority, type, search, pageable));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Retrieve a single job and its state transition history")
    public ResponseEntity<JobResponse> getJob(@PathVariable UUID id) {
        return ResponseEntity.ok(jobService.getJob(id));
    }

    @PostMapping("/{id}/retry")
    @Operation(summary = "Manually retry an eligible FAILED or DEAD job")
    public ResponseEntity<JobResponse> retryJob(@PathVariable UUID id) {
        return ResponseEntity.ok(jobService.retryJob(id));
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel an eligible non-terminal job")
    public ResponseEntity<JobResponse> cancelJob(@PathVariable UUID id) {
        return ResponseEntity.ok(jobService.cancelJob(id));
    }

    @GetMapping("/{id}/attempts")
    @Operation(summary = "View execution attempts for a job")
    public ResponseEntity<List<JobAttemptResponse>> getJobAttempts(@PathVariable UUID id) {
        return ResponseEntity.ok(jobService.getJobAttempts(id));
    }

    @GetMapping("/{id}/artifact")
    @Operation(summary = "Download the generated artifact file (PDF, CSV, PNG/JPEG, or text) for a completed job")
    public ResponseEntity<byte[]> downloadArtifact(@PathVariable UUID id) {
        JobResponse job = jobService.getJob(id);
        if (job.status() != JobStatus.COMPLETED || job.result() == null) {
            throw new InvalidJobStateException("Artifacts are only available for COMPLETED jobs");
        }
        Map<String, Object> result = job.result();
        byte[] content;
        MediaType mediaType;
        String fileName;

        if (result.get("pdfBase64") instanceof String pdfB64 && !pdfB64.isBlank()) {
            content = Base64.getDecoder().decode(pdfB64);
            mediaType = MediaType.APPLICATION_PDF;
            fileName = result.get("fileName") instanceof String fn ? fn : "taskmesh-" + id + ".pdf";
        } else if (result.get("outputBase64") instanceof String imgB64 && !imgB64.isBlank()) {
            content = Base64.getDecoder().decode(imgB64);
            String ct = result.get("contentType") instanceof String s ? s : "image/png";
            mediaType = MediaType.parseMediaType(ct);
            fileName = result.get("fileName") instanceof String fn ? fn : "taskmesh-" + id + ".png";
        } else if (result.get("csvContent") instanceof String csv && !csv.isBlank()) {
            content = csv.getBytes(StandardCharsets.UTF_8);
            mediaType = MediaType.parseMediaType("text/csv; charset=utf-8");
            fileName = "taskmesh-" + id + ".csv";
        } else if (result.get("summaryReportText") instanceof String summaryTxt && !summaryTxt.isBlank()) {
            content = summaryTxt.getBytes(StandardCharsets.UTF_8);
            mediaType = MediaType.TEXT_PLAIN;
            fileName = "taskmesh-summary-" + id + ".txt";
        } else if (result.get("transformedText") instanceof String txt) {
            content = txt.getBytes(StandardCharsets.UTF_8);
            mediaType = MediaType.TEXT_PLAIN;
            fileName = "taskmesh-" + id + ".txt";
        } else {
            throw new ResourceNotFoundException("No downloadable artifact exists for job " + id);
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(mediaType);
        headers.setContentDisposition(ContentDisposition.attachment().filename(fileName).build());
        return ResponseEntity.ok().headers(headers).body(content);
    }
}
