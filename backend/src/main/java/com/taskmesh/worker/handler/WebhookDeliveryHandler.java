package com.taskmesh.worker.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskmesh.job.domain.JobEntity;
import com.taskmesh.job.domain.JobType;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Delivers real HTTP webhooks (or calls external endpoints) with response timing,
 * status verification, and retryable vs non-retryable classification.
 */
@Component
public class WebhookDeliveryHandler implements JobHandler {

    private static final Set<String> SUPPORTED_METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD");
    private static final int DEFAULT_TIMEOUT_MS = 10_000;
    private static final int MAX_TIMEOUT_MS = 25_000;
    private static final int MAX_SNIPPET_LENGTH = 500;

    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final HttpClient httpClient;

    public WebhookDeliveryHandler(ObjectMapper objectMapper, Clock clock) {
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    @Override
    public JobType supportedType() {
        return JobType.WEBHOOK_DELIVERY;
    }

    @Override
    public Map<String, Object> execute(JobEntity job) throws Exception {
        Map<String, Object> payload = job.getPayload();
        if (Boolean.TRUE.equals(payload.get("simulateNonRetryableFailure"))) {
            throw new NonRetryableJobException("Simulated permanent webhook delivery failure");
        }
        if (Boolean.TRUE.equals(payload.get("simulateFailure"))) {
            throw new IllegalStateException("Simulated transient webhook delivery failure");
        }

        URI uri = parseAndValidateUri(payload.get("url"));
        String method = parseMethod(payload.get("method"));
        int timeoutMs = parseTimeoutMs(payload.get("timeoutMs"));

        HttpRequest.Builder requestBuilder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMillis(timeoutMs));

        boolean hasContentType = false;
        if (payload.get("headers") instanceof Map<?, ?> headersMap) {
            for (Map.Entry<?, ?> entry : headersMap.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) {
                    continue;
                }
                String name = String.valueOf(entry.getKey()).trim();
                String value = String.valueOf(entry.getValue());
                if (!name.isEmpty()) {
                    if ("content-type".equalsIgnoreCase(name)) {
                        hasContentType = true;
                    }
                    try {
                        requestBuilder.header(name, value);
                    } catch (IllegalArgumentException ex) {
                        throw new NonRetryableJobException("Invalid HTTP header '" + name + "': " + ex.getMessage());
                    }
                }
            }
        }

        HttpRequest.BodyPublisher bodyPublisher = buildBodyPublisher(method, payload.get("body"), hasContentType, requestBuilder);
        requestBuilder.method(method, bodyPublisher);

        long startNanos = System.nanoTime();
        HttpResponse<String> response;
        try {
            response = httpClient.send(requestBuilder.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException ex) {
            throw new IllegalStateException("Webhook I/O error calling " + uri + ": " + ex.getMessage(), ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Webhook delivery interrupted calling " + uri, ex);
        }
        long elapsedMs = Math.max(1L, (System.nanoTime() - startNanos) / 1_000_000L);

        int statusCode = response.statusCode();
        String snippet = truncate(response.body());

        if (statusCode == 408 || statusCode == 429 || statusCode >= 500) {
            throw new IllegalStateException("Webhook endpoint returned retryable HTTP " + statusCode
                    + (snippet.isEmpty() ? "" : ": " + snippet));
        }
        if (statusCode >= 400) {
            throw new NonRetryableJobException("Webhook endpoint rejected request with HTTP " + statusCode
                    + (snippet.isEmpty() ? "" : ": " + snippet));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("delivered", true);
        result.put("url", uri.toString());
        result.put("method", method);
        result.put("statusCode", statusCode);
        result.put("responseTimeMs", elapsedMs);
        result.put("responseSnippet", snippet);
        result.put("deliveredAt", clock.instant().toString());
        return result;
    }

    private URI parseAndValidateUri(Object rawUrl) {
        if (!(rawUrl instanceof String urlText) || urlText.isBlank()) {
            throw new NonRetryableJobException("Payload field 'url' must be a non-blank HTTP(S) URL");
        }
        URI uri;
        try {
            uri = URI.create(urlText.trim());
        } catch (IllegalArgumentException ex) {
            throw new NonRetryableJobException("Invalid webhook URL: " + ex.getMessage());
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new NonRetryableJobException("Webhook URL scheme must be http or https");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new NonRetryableJobException("Webhook URL must contain a valid host");
        }
        String normalizedHost = host.toLowerCase(Locale.ROOT);
        if (normalizedHost.startsWith("169.254.") || "fd00:ec2::254".equals(normalizedHost)) {
            throw new NonRetryableJobException("Webhook requests to cloud metadata addresses are blocked");
        }
        return uri;
    }

    private String parseMethod(Object rawMethod) {
        String method = rawMethod == null ? "POST" : String.valueOf(rawMethod).trim().toUpperCase(Locale.ROOT);
        if (!SUPPORTED_METHODS.contains(method)) {
            throw new NonRetryableJobException("Unsupported HTTP method: " + method);
        }
        return method;
    }

    private int parseTimeoutMs(Object rawTimeout) {
        if (rawTimeout instanceof Number num) {
            long requested = num.longValue();
            if (requested < 500) {
                return 500;
            }
            return (int) Math.min(MAX_TIMEOUT_MS, requested);
        }
        return DEFAULT_TIMEOUT_MS;
    }

    private HttpRequest.BodyPublisher buildBodyPublisher(
            String method,
            Object rawBody,
            boolean hasContentType,
            HttpRequest.Builder builder
    ) throws Exception {
        if ("GET".equals(method) || "HEAD".equals(method) || rawBody == null) {
            return HttpRequest.BodyPublishers.noBody();
        }
        if (rawBody instanceof String textBody) {
            if (!hasContentType) {
                builder.header("Content-Type", "text/plain; charset=utf-8");
            }
            return HttpRequest.BodyPublishers.ofString(textBody);
        }
        if (!hasContentType) {
            builder.header("Content-Type", "application/json");
        }
        return HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(rawBody));
    }

    private String truncate(String body) {
        if (body == null || body.isBlank()) {
            return "";
        }
        String trimmed = body.trim();
        return trimmed.length() <= MAX_SNIPPET_LENGTH
                ? trimmed
                : trimmed.substring(0, MAX_SNIPPET_LENGTH) + "...";
    }
}
