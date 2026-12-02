package com.taskmesh.security;

import com.taskmesh.common.config.TaskMeshProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Per-minute API rate limiter using Redis fixed-window counters with an automatic
 * in-memory fallback when Redis is unavailable.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private final TaskMeshProperties properties;
    private final StringRedisTemplate redisTemplate;
    private final SecurityJsonErrorWriter errorWriter;
    private final Clock clock;
    private final ConcurrentHashMap<String, AtomicInteger> localCounters = new ConcurrentHashMap<>();
    private volatile long lastClearedBucket = -1L;

    public RateLimitFilter(
            TaskMeshProperties properties,
            StringRedisTemplate redisTemplate,
            SecurityJsonErrorWriter errorWriter,
            Clock clock
    ) {
        this.properties = properties;
        this.redisTemplate = redisTemplate;
        this.errorWriter = errorWriter;
        this.clock = clock;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!properties.getRateLimit().isEnabled()) {
            return true;
        }
        String uri = request.getRequestURI();
        return uri == null || !uri.startsWith("/api/v1/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        int limit = Math.max(1, properties.getRateLimit().getRequestsPerMinute());
        long bucket = clock.instant().getEpochSecond() / 60;
        String subject = resolveSubjectKey(request);
        String counterKey = "taskmesh:ratelimit:" + subject + ":" + bucket;

        long count = incrementCounter(counterKey, bucket);
        long remaining = Math.max(0L, limit - count);
        response.setHeader("X-RateLimit-Limit", String.valueOf(limit));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(remaining));

        if (count > limit) {
            errorWriter.writeError(
                    response,
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Rate limit exceeded (" + limit + " requests/minute)",
                    request.getRequestURI()
            );
            return;
        }

        filterChain.doFilter(request, response);
    }

    private String resolveSubjectKey(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof AuthenticatedPrincipal principal) {
            return "user:" + principal.userId();
        }
        return "ip:" + request.getRemoteAddr();
    }

    private long incrementCounter(String counterKey, long bucket) {
        try {
            Long value = redisTemplate.opsForValue().increment(counterKey);
            if (value != null) {
                if (value == 1L) {
                    redisTemplate.expire(counterKey, Duration.ofSeconds(65));
                }
                return value;
            }
        } catch (Exception ex) {
            log.debug("Redis unavailable for rate limiting; using local fallback: {}", ex.getMessage());
        }

        if (bucket != lastClearedBucket) {
            localCounters.clear();
            lastClearedBucket = bucket;
        }
        return localCounters.computeIfAbsent(counterKey, ignored -> new AtomicInteger(0)).incrementAndGet();
    }
}
