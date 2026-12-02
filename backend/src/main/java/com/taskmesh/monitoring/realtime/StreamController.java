package com.taskmesh.monitoring.realtime;

import com.taskmesh.security.AuthenticatedPrincipal;
import com.taskmesh.security.CurrentUserProvider;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/v1/stream")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Tag(name = "Realtime Stream", description = "Server-Sent Events stream for live job and workflow updates")
public class StreamController {

    private final ObjectProvider<RealtimeEventHub> eventHubProvider;
    private final CurrentUserProvider currentUserProvider;

    public StreamController(
            ObjectProvider<RealtimeEventHub> eventHubProvider,
            CurrentUserProvider currentUserProvider
    ) {
        this.eventHubProvider = eventHubProvider;
        this.currentUserProvider = currentUserProvider;
    }

    @GetMapping(value = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Subscribe to real-time job and workflow status updates via SSE")
    public SseEmitter streamEvents() {
        RealtimeEventHub hub = eventHubProvider.getIfAvailable();
        if (hub == null) {
            SseEmitter fallback = new SseEmitter(60_000L);
            fallback.complete();
            return fallback;
        }
        AuthenticatedPrincipal principal = currentUserProvider.getCurrentPrincipal().orElse(null);
        return hub.register(principal);
    }
}
