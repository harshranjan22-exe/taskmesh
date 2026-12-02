package com.taskmesh.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskmesh.auth.repository.ApiKeyRepository;
import com.taskmesh.auth.repository.UserRepository;
import com.taskmesh.common.config.TaskMeshProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.time.Clock;

/**
 * Configures stateless JWT and API-key authentication, rate limiting, and authorization rules
 * for the TaskMesh REST API server.
 */
@Configuration
@EnableMethodSecurity
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtService jwtService,
            UserRepository userRepository,
            ApiKeyRepository apiKeyRepository,
            StringRedisTemplate redisTemplate,
            TaskMeshProperties properties,
            ObjectMapper objectMapper,
            Clock clock
    ) throws Exception {
        SecurityJsonErrorWriter errorWriter = new SecurityJsonErrorWriter(objectMapper, clock);
        JwtAndApiKeyAuthFilter authFilter = new JwtAndApiKeyAuthFilter(
                jwtService, userRepository, apiKeyRepository, errorWriter, clock
        );
        RateLimitFilter rateLimitFilter = new RateLimitFilter(properties, redisTemplate, errorWriter, clock);

        return http
                .cors(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(errorWriter)
                        .accessDeniedHandler(errorWriter)
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/api/v1/auth/register", "/api/v1/auth/login").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/info").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .anyRequest().authenticated()
                )
                .addFilterBefore(authFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(rateLimitFilter, JwtAndApiKeyAuthFilter.class)
                .build();
    }
}
