package com.taskmesh.monitoring.controller;

import com.taskmesh.monitoring.dto.QueueInfoResponse;
import com.taskmesh.monitoring.service.QueueMonitorService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/queues")
@Tag(name = "Queues", description = "Inspect RabbitMQ job queue depths and consumer counts")
public class QueueController {

    private final QueueMonitorService queueMonitorService;

    public QueueController(QueueMonitorService queueMonitorService) {
        this.queueMonitorService = queueMonitorService;
    }

    @GetMapping
    @Operation(summary = "List queue depths and active consumer counts")
    public ResponseEntity<List<QueueInfoResponse>> listQueues() {
        return ResponseEntity.ok(queueMonitorService.getQueues());
    }
}
