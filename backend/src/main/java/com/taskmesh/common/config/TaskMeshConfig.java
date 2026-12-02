package com.taskmesh.common.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;

/**
 * Shared infrastructure beans and OpenAPI metadata configuration.
 */
@Configuration
@EnableConfigurationProperties(TaskMeshProperties.class)
public class TaskMeshConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public OpenAPI taskMeshOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("TaskMesh API")
                        .version("v1")
                        .description("Distributed Background Job Processing and Workflow Management Platform"));
    }
}
