package com.taskmesh;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entry point for the TaskMesh backend.
 * Runs as either the REST API server (profile: api) or an independent
 * background worker process (profile: worker) depending on the active Spring profile.
 */
@SpringBootApplication
@EnableScheduling
public class TaskMeshApplication {

    public static void main(String[] args) {
        SpringApplication.run(TaskMeshApplication.class, args);
    }
}
