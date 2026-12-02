package com.taskmesh.worker;

import com.taskmesh.worker.domain.WorkerEntity;
import com.taskmesh.worker.domain.WorkerStatus;
import com.taskmesh.worker.repository.WorkerRepository;
import com.taskmesh.worker.service.WorkerIdentity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("worker")
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class WorkerProfileStartupTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    @ServiceConnection
    static RabbitMQContainer rabbitmq = new RabbitMQContainer("rabbitmq:3.13-management-alpine");

    @Autowired
    private WorkerRepository workerRepository;

    @Autowired
    private WorkerIdentity workerIdentity;

    @Test
    void headlessWorkerProfileBootsAndRegistersHeartbeat() {
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            WorkerEntity entity = workerRepository.findById(workerIdentity.getWorkerId()).orElse(null);
            assertThat(entity).isNotNull();
            assertThat(entity.getStatus()).isEqualTo(WorkerStatus.UP);
        });
    }
}
