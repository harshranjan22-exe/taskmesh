# ADR 0001: Modular Monolith with Spring Profile Separation

## Status
Accepted

## Context
TaskMesh needs two distinct runtime responsibilities:
1. **API Control Plane**: Exposes secured REST endpoints, manages job persistence/idempotency, caches dashboard queries, and runs background coordination schedulers (outbox poller, retry scheduler, lease recovery, one-time job scheduler).
2. **Worker Execution Plane**: Runs headless consumers that pull work from RabbitMQ, execute job handlers concurrently, emit heartbeats, and renew/complete leases.

Splitting these into two separate repositories or Maven modules early increases dependency duplication (JPA entities, DTOs, enums, Flyway migrations, shared domain rules) without changing the underlying runtime topology.

## Decision
Keep a single Spring Boot application (`com.taskmesh`) organized by domain package (`auth`, `job`, `messaging`, `outbox`, `worker`, `scheduler`, `monitoring`, `security`, `common`) and separate runtime behavior using Spring Boot profiles:
- `SPRING_PROFILES_ACTIVE=api`: Starts embedded Tomcat (`web-application-type: servlet`), security filters, OpenAPI UI, and control-plane schedulers; disables RabbitMQ worker listeners.
- `SPRING_PROFILES_ACTIVE=worker`: Starts headless (`web-application-type: none`), disables HTTP server, outbox/retry/scheduler pollers, and starts manual-ack RabbitMQ consumers + worker heartbeats.

## Consequences
- **Positive**: Shared domain types (`JobEntity`, `JobStateMachine`, `JobType`) stay strongly typed across API and worker; a single `taskmesh-backend:latest` Docker image scales both roles independently via `docker compose up --scale worker=N`.
- **Negative / Guardrail**: Shared `@Configuration` beans needed by `worker`-profile services (such as `PasswordEncoder`) must not live inside servlet-only `@ConditionalOnWebApplication` configs (`SecurityConfig`); validated via `WorkerProfileStartupTest`.
- **Future Evolution**: Extracting `worker` into a standalone deployable artifact later only requires moving domain contracts into a shared library module.
