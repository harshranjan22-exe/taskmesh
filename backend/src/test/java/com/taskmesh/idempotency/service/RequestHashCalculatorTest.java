package com.taskmesh.idempotency.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobType;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RequestHashCalculatorTest {

    private final RequestHashCalculator calculator = new RequestHashCalculator(new ObjectMapper());

    @Test
    void producesIdenticalHashRegardlessOfMapKeyOrder() {
        Map<String, Object> payloadA = new LinkedHashMap<>();
        payloadA.put("alpha", 1);
        payloadA.put("beta", "two");

        Map<String, Object> payloadB = new LinkedHashMap<>();
        payloadB.put("beta", "two");
        payloadB.put("alpha", 1);

        String hashA = calculator.hashCreateJobRequest(JobType.TEXT_PROCESSING, JobPriority.MEDIUM, 3, payloadA);
        String hashB = calculator.hashCreateJobRequest(JobType.TEXT_PROCESSING, JobPriority.MEDIUM, 3, payloadB);

        assertThat(hashA).hasSize(64).isEqualTo(hashB);
    }

    @Test
    void producesDifferentHashWhenPayloadOrPriorityDiffers() {
        Map<String, Object> payload = Map.of("text", "hello");

        String baseHash = calculator.hashCreateJobRequest(JobType.TEXT_PROCESSING, JobPriority.MEDIUM, 3, payload);
        String diffPriority = calculator.hashCreateJobRequest(JobType.TEXT_PROCESSING, JobPriority.HIGH, 3, payload);
        String diffPayload = calculator.hashCreateJobRequest(JobType.TEXT_PROCESSING, JobPriority.MEDIUM, 3, Map.of("text", "world"));

        assertThat(baseHash).isNotEqualTo(diffPriority);
        assertThat(baseHash).isNotEqualTo(diffPayload);
    }
}
