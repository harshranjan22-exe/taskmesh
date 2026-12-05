package com.taskmesh.common.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Arrays;

/**
 * Configures Cross-Origin Resource Sharing (CORS) so the React dashboard
 * can call the API server during local development, Docker, and cloud deployments.
 */
@Configuration
public class CorsConfig implements WebMvcConfigurer {

    private final String[] allowedOrigins;

    public CorsConfig(
            @Value("${taskmesh.cors.allowed-origins:http://localhost:5173,http://127.0.0.1:5173,http://localhost:3000}")
            String[] allowedOrigins
    ) {
        this.allowedOrigins = Arrays.stream(allowedOrigins)
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toArray(String[]::new);
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOriginPatterns(allowedOrigins)
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .exposedHeaders("Location", "X-Idempotency-Replay")
                .maxAge(3600);

        registry.addMapping("/actuator/health")
                .allowedOriginPatterns(allowedOrigins)
                .allowedMethods("GET", "OPTIONS");
    }
}
