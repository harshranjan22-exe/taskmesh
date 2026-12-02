package com.taskmesh.monitoring.realtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskmesh.security.AuthenticatedPrincipal;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Maintains active Server-Sent Event streams on the API server and broadcasts
 * matching Redis Pub/Sub job/workflow updates to authorized connected clients.
 */
@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class RealtimeEventHub implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(RealtimeEventHub.class);
    private static final long EMITTER_TIMEOUT_MS = 30 * 60 * 1000L;

    private record Subscriber(UUID userId, boolean admin, SseEmitter emitter) {
    }

    private final CopyOnWriteArrayList<Subscriber> subscribers = new CopyOnWriteArrayList<>();
    private final ObjectProvider<RedisConnectionFactory> connectionFactoryProvider;
    private final ObjectMapper objectMapper;
    private volatile RedisMessageListenerContainer listenerContainer;

    public RealtimeEventHub(
            ObjectProvider<RedisConnectionFactory> connectionFactoryProvider,
            ObjectMapper objectMapper
    ) {
        this.connectionFactoryProvider = connectionFactoryProvider;
        this.objectMapper = objectMapper;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void startRedisSubscription() {
        RedisConnectionFactory connectionFactory = connectionFactoryProvider.getIfAvailable();
        if (connectionFactory == null || this.listenerContainer != null) {
            return;
        }
        try {
            try (RedisConnection connection = connectionFactory.getConnection()) {
                connection.ping();
            }
            RedisMessageListenerContainer container = new RedisMessageListenerContainer();
            container.setConnectionFactory(connectionFactory);
            container.addMessageListener(this, new ChannelTopic(JobRealtimePublisher.CHANNEL));
            container.afterPropertiesSet();
            container.start();
            this.listenerContainer = container;
            log.info("Subscribed SSE RealtimeEventHub to Redis channel '{}'", JobRealtimePublisher.CHANNEL);
        } catch (Exception ex) {
            log.warn("Redis Pub/Sub unavailable at startup; real-time SSE Redis listener disabled: {}",
                    ex.getMessage());
        }
    }

    @PreDestroy
    public void shutdown() {
        RedisMessageListenerContainer container = this.listenerContainer;
        if (container != null) {
            try {
                container.destroy();
            } catch (Exception ex) {
                log.debug("Ignoring error while shutting down Redis listener container: {}", ex.getMessage());
            }
        }
    }

    public SseEmitter register(AuthenticatedPrincipal principal) {
        SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT_MS);
        Subscriber sub = new Subscriber(
                principal != null ? principal.userId() : null,
                principal != null && principal.isAdmin(),
                emitter
        );
        subscribers.add(sub);

        emitter.onCompletion(() -> subscribers.remove(sub));
        emitter.onTimeout(() -> subscribers.remove(sub));
        emitter.onError(ex -> subscribers.remove(sub));

        try {
            emitter.send(SseEmitter.event().name("connected").data("{\"status\":\"connected\"}"));
        } catch (IOException ex) {
            subscribers.remove(sub);
        }
        return emitter;
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String rawJson = new String(message.getBody(), StandardCharsets.UTF_8);
        RealtimeJobEvent event;
        try {
            event = objectMapper.readValue(rawJson, RealtimeJobEvent.class);
        } catch (Exception ex) {
            log.debug("Ignoring malformed realtime payload: {}", ex.getMessage());
            return;
        }
        broadcast(event, rawJson);
    }

    public void broadcast(RealtimeJobEvent event, String rawJson) {
        for (Subscriber sub : List.copyOf(subscribers)) {
            if (!isAuthorized(sub, event)) {
                continue;
            }
            try {
                sub.emitter().send(SseEmitter.event().name("taskmesh-update").data(rawJson));
            } catch (Exception ex) {
                subscribers.remove(sub);
                sub.emitter().complete();
            }
        }
    }

    @Scheduled(fixedDelay = 20_000)
    public void sendKeepalive() {
        for (Subscriber sub : List.copyOf(subscribers)) {
            try {
                sub.emitter().send(SseEmitter.event().comment("keepalive"));
            } catch (Exception ex) {
                subscribers.remove(sub);
            }
        }
    }

    private boolean isAuthorized(Subscriber sub, RealtimeJobEvent event) {
        if (sub.admin()) {
            return true;
        }
        if (sub.userId() == null || event.userId() == null) {
            return sub.userId() == null;
        }
        return sub.userId().equals(event.userId());
    }
}
