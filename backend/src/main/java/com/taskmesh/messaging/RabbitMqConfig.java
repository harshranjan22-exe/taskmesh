package com.taskmesh.messaging;

import com.taskmesh.job.domain.JobPriority;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.EnumMap;
import java.util.Map;

/**
 * Declares TaskMesh's durable RabbitMQ exchanges, priority queues, bindings, and dead-letter queue.
 */
@Configuration
public class RabbitMqConfig {

    public static final String JOBS_EXCHANGE = "taskmesh.jobs.exchange";
    public static final String DLX_EXCHANGE = "taskmesh.jobs.dlx";

    public static final String HIGH_QUEUE = "taskmesh.jobs.high";
    public static final String MEDIUM_QUEUE = "taskmesh.jobs.medium";
    public static final String LOW_QUEUE = "taskmesh.jobs.low";
    public static final String DLQ_QUEUE = "taskmesh.jobs.dlq";

    public static final String HIGH_ROUTING_KEY = "job.priority.high";
    public static final String MEDIUM_ROUTING_KEY = "job.priority.medium";
    public static final String LOW_ROUTING_KEY = "job.priority.low";
    public static final String DLQ_ROUTING_KEY = "job.dlq";

    private static final Map<JobPriority, String> PRIORITY_ROUTING_KEYS = new EnumMap<>(JobPriority.class);

    static {
        PRIORITY_ROUTING_KEYS.put(JobPriority.HIGH, HIGH_ROUTING_KEY);
        PRIORITY_ROUTING_KEYS.put(JobPriority.MEDIUM, MEDIUM_ROUTING_KEY);
        PRIORITY_ROUTING_KEYS.put(JobPriority.LOW, LOW_ROUTING_KEY);
    }

    public static String routingKeyFor(JobPriority priority) {
        return PRIORITY_ROUTING_KEYS.getOrDefault(priority, MEDIUM_ROUTING_KEY);
    }

    @Bean
    public DirectExchange jobsExchange() {
        return new DirectExchange(JOBS_EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange deadLetterExchange() {
        return new DirectExchange(DLX_EXCHANGE, true, false);
    }

    @Bean
    public Queue highPriorityQueue() {
        return durableJobQueue(HIGH_QUEUE);
    }

    @Bean
    public Queue mediumPriorityQueue() {
        return durableJobQueue(MEDIUM_QUEUE);
    }

    @Bean
    public Queue lowPriorityQueue() {
        return durableJobQueue(LOW_QUEUE);
    }

    @Bean
    public Queue deadLetterQueue() {
        return QueueBuilder.durable(DLQ_QUEUE).build();
    }

    @Bean
    public Binding highPriorityBinding(Queue highPriorityQueue, DirectExchange jobsExchange) {
        return BindingBuilder.bind(highPriorityQueue).to(jobsExchange).with(HIGH_ROUTING_KEY);
    }

    @Bean
    public Binding mediumPriorityBinding(Queue mediumPriorityQueue, DirectExchange jobsExchange) {
        return BindingBuilder.bind(mediumPriorityQueue).to(jobsExchange).with(MEDIUM_ROUTING_KEY);
    }

    @Bean
    public Binding lowPriorityBinding(Queue lowPriorityQueue, DirectExchange jobsExchange) {
        return BindingBuilder.bind(lowPriorityQueue).to(jobsExchange).with(LOW_ROUTING_KEY);
    }

    @Bean
    public Binding deadLetterBinding(Queue deadLetterQueue, DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(deadLetterQueue).to(deadLetterExchange).with(DLQ_ROUTING_KEY);
    }

    @Bean
    public MessageConverter jacksonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory, MessageConverter jacksonMessageConverter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jacksonMessageConverter);
        template.setMandatory(true);
        return template;
    }

    private Queue durableJobQueue(String queueName) {
        return QueueBuilder.durable(queueName)
                .deadLetterExchange(DLX_EXCHANGE)
                .deadLetterRoutingKey(DLQ_ROUTING_KEY)
                .build();
    }
}
