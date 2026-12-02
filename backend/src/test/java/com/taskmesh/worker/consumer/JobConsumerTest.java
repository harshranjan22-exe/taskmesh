package com.taskmesh.worker.consumer;

import com.rabbitmq.client.Channel;
import com.taskmesh.common.config.TaskMeshProperties;
import com.taskmesh.job.domain.JobPriority;
import com.taskmesh.job.domain.JobType;
import com.taskmesh.messaging.JobDispatchMessage;
import com.taskmesh.worker.service.JobExecutionService;
import com.taskmesh.worker.service.WorkerIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JobConsumerTest {

    @Mock
    private JobExecutionService executionService;

    @Mock
    private Channel channel;

    private JobConsumer consumer;

    @BeforeEach
    void setUp() {
        TaskMeshProperties properties = new TaskMeshProperties();
        properties.getWorker().setId("worker-test-1");
        consumer = new JobConsumer(executionService, new WorkerIdentity(properties));
    }

    @Test
    void acknowledgesMessageWhenExecutionCompletesOrSchedulesRetry() throws Exception {
        UUID completedId = UUID.randomUUID();
        when(executionService.processJob(completedId, "worker-test-1"))
                .thenReturn(JobExecutionService.ExecutionOutcome.COMPLETED);
        consumer.consumeHighPriority(new JobDispatchMessage(completedId, JobType.TEXT_PROCESSING, JobPriority.HIGH), channel, 42L);
        verify(channel).basicAck(42L, false);

        UUID retryId = UUID.randomUUID();
        when(executionService.processJob(retryId, "worker-test-1"))
                .thenReturn(JobExecutionService.ExecutionOutcome.RETRY_WAIT);
        consumer.consumeMediumPriority(new JobDispatchMessage(retryId, JobType.TEXT_PROCESSING, JobPriority.MEDIUM), channel, 43L);
        verify(channel).basicAck(43L, false);
    }

    @Test
    void nacksDeadJobToDeadLetterQueue() throws Exception {
        UUID deadId = UUID.randomUUID();
        when(executionService.processJob(deadId, "worker-test-1"))
                .thenReturn(JobExecutionService.ExecutionOutcome.DEAD);

        consumer.consumeLowPriority(new JobDispatchMessage(deadId, JobType.REPORT_GENERATION, JobPriority.LOW), channel, 55L);

        verify(channel).basicNack(55L, false, false);
    }

    @Test
    void rejectsMalformedMessageToDeadLetterQueue() throws Exception {
        consumer.consumeMediumPriority(new JobDispatchMessage(null, JobType.TEXT_PROCESSING, JobPriority.MEDIUM), channel, 7L);

        verifyNoInteractions(executionService);
        verify(channel).basicNack(7L, false, false);
    }

    @Test
    void nacksToDlqWhenDurableRecordingThrows() throws Exception {
        UUID jobId = UUID.randomUUID();
        JobDispatchMessage message = new JobDispatchMessage(jobId, JobType.REPORT_GENERATION, JobPriority.LOW);
        when(executionService.processJob(jobId, "worker-test-1"))
                .thenThrow(new RuntimeException("Database unavailable"));

        consumer.consumeLowPriority(message, channel, 99L);

        verify(channel).basicNack(99L, false, false);
    }
}
