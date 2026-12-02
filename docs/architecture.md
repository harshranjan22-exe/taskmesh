# TaskMesh Architecture

## Overview
TaskMesh is a distributed background job processing platform built with a **modular monolith** API server, **independent worker processes**, and a **React + TypeScript + Tailwind CSS monitoring dashboard**.

A single Spring Boot codebase (`com.taskmesh`) switches runtime roles via Spring profiles:
- **`api` profile** (`application-api.yml`): Runs the secured REST server (`8080`), outbox publisher, retry scheduler, lease recovery scheduler, scheduled job poller, monitoring endpoints, and Redis-backed rate limiter.
- **`worker` profile** (`application-worker.yml`): Runs headless (`web-application-type: none`), registers in PostgreSQL (`workers`), emits periodic heartbeats, consumes from RabbitMQ with manual acks, and marks itself `STOPPED` on graceful shutdown.

## Authentication, Authorization & Rate Limiting (Phase 7)

```mermaid
flowchart LR
    Client["Client / React UI"] -->|"Authorization: Bearer JWT or X-API-Key"| AuthFilter["JwtAndApiKeyAuthFilter"]
    AuthFilter -->|"Validates JWT / SHA-256 API Key"| RateFilter["RateLimitFilter (Redis fixed-window)"]
    RateFilter -->|"Under limit"| Controller["REST Controllers + Ownership Checks"]
    RateFilter -->|"Exceeded"| R429["429 Too Many Requests"]
    Controller -->|"USER: own jobs only / ADMIN: all jobs"| Service["JobService / ScheduledJobService / DashboardStatsService"]
```

### Security Highlights
- **Password Storage**: Hashed with BCrypt (`BCryptPasswordEncoder`). Raw passwords and hashes are never returned in API responses or logs.
- **Stateless JWT**: Signed HMAC-SHA256 tokens (`sub=userId`, `email`, `role`, `exp`) verified per request alongside `user.isEnabled()`.
- **API Keys**: Prefixed `tm_` secrets generated with `SecureRandom`; only the SHA-256 hash (`key_hash`) and `key_prefix` are stored in PostgreSQL (`api_keys`). Raw keys are shown once at creation and can be revoked anytime.
- **User-Scoped Isolation**: Standard `USER` accounts can only view, list, retry, cancel, or inspect attempts for jobs and scheduled jobs they own (`403 Forbidden` on cross-user access). `ADMIN` accounts can inspect across users. Idempotency keys are scoped per `userId`.
- **Rate Limiting**: Per-minute fixed-window limiter backed by Redis (`INCR` + `EXPIRE`) with in-memory fallback, returning `429 Too Many Requests` and `X-RateLimit-*` headers.

## Container Deployment & CI/CD (Phase 8)

```mermaid
flowchart LR
    Browser["Browser (:3000)"] -->|"Static SPA + /api/* + /actuator/*"| Frontend["frontend (Nginx Alpine)"]
    Frontend -->|"Reverse proxy"| Api["api (Spring Boot - api profile)"]
    Api --> Postgres["postgres (PostgreSQL 16)"]
    Api --> RabbitMQ["rabbitmq (RabbitMQ 3.13)"]
    Api --> Redis["redis (Redis 7)"]
    Worker1["worker-1 (worker profile)"] --> Postgres
    Worker1 --> RabbitMQ
    Worker2["worker-2 (worker profile)"] --> Postgres
    Worker2 --> RabbitMQ
```

- **Backend Image (`backend/Dockerfile`)**: Multi-stage Maven (`maven:3.9-eclipse-temurin-21`) -> JRE (`eclipse-temurin:21-jre-alpine`) build running as non-root user `taskmesh`. Both `api` and scaled `worker` services share `taskmesh-backend:latest`.
- **Frontend Image (`frontend/Dockerfile` + `frontend/nginx.conf`)**: Multi-stage Node 22 build (`npm ci && npm run build`) served by `nginx:1.27-alpine`, proxying `/api/` and `/actuator/` to `http://api:8080` and exposing `/healthz`.
- **CI Pipeline (`.github/workflows/ci.yml`)**: Runs three jobs on push/PR to `main` — `backend-test` (`./mvnw -B test` with Docker/Testcontainers), `frontend-build` (`npm ci && npm run build`), and `docker-build` (`docker compose config --quiet` + `docker compose build api frontend`).

## Job Submission & Outbox Delivery Flow

```mermaid
sequenceDiagram
    autonumber
    participant Client as Client / UI
    participant API as API Server (JobService)
    participant PG as PostgreSQL 16
    participant Outbox as OutboxPublisher (Async Pool)
    participant RMQ as RabbitMQ Exchange

    Client->>API: POST /api/v1/jobs (JWT / X-API-Key, optional Idempotency-Key)
    API->>PG: BEGIN TX -> check idempotency_records -> INSERT jobs + job_events + outbox_events -> COMMIT
    API-->>Client: 201 Created (JobResponse)
    Note over API,Outbox: AFTER_COMMIT releases HTTP DB connection, then dispatches async
    Outbox->>PG: SELECT ... FOR UPDATE SKIP LOCKED (claim PENDING outbox_events)
    Outbox->>RMQ: Publish JobDispatchMessage (job.priority.high / medium / low) + Confirm
    Outbox->>PG: Transition job CREATED -> QUEUED and mark outbox_events PUBLISHED
```

## Worker Execution, Retries, DLQ & Crash Recovery

```mermaid
flowchart TD
    Queue["RabbitMQ Priority Queues (HIGH / MEDIUM / LOW)"] -->|"Manual Ack"| Consumer["Worker Consumer (worker profile)"]
    Consumer -->|"Atomic Lease Claim (lease_owner, lease_expires_at)"| Exec["JobHandler Execution + JobAttempt"]
    Exec -->|"Succeeded"| Done["Mark COMPLETED + ACK"]
    Exec -->|"Retryable Error (attempts < max)"| Retry["Mark RETRY_SCHEDULED + next_retry_at (Exponential Backoff) + ACK"]
    Retry -->|"RetryScheduler polls due jobs"| Queue
    Exec -->|"Non-Retryable or Exhausted"| Dead["Mark DEAD + Publish to taskmesh.jobs.dlx -> taskmesh.jobs.dlq + ACK"]
    Exec -.->|"Worker crash / no ACK before lease_expires_at"| Stale["LeaseRecoveryScheduler (stale worker > 30s, expired lease > 60s)"]
    Stale -->|"Close TIMED_OUT attempt & re-enqueue"| Queue
```

## Incremental Roadmap
- **Phase 1 (Done)**: Project skeleton, Docker Compose infrastructure, Spring Boot profiles, and starter documentation.
- **Phase 2 (Done)**: PostgreSQL schema via Flyway, JPA domain model, state machine, validation, global error handling, and core Job REST APIs.
- **Phase 3 (Done)**: RabbitMQ priority queues + DLX/DLQ, transactional outbox dispatch, worker execution engine, and job handlers.
- **Phase 4 (Done)**: Exponential backoff retries, delayed retry scheduling, retryable vs non-retryable errors, DLQ isolation, and request/worker idempotency.
- **Phase 5 (Done)**: Worker registration/heartbeats, stale lease recovery + fencing, one-time scheduled jobs, queue/worker/dashboard APIs, and Redis caching.
- **Phase 6 (Done)**: React + TypeScript + Tailwind CSS monitoring dashboard + backend CORS & search filtering.
- **Phase 7 (Done)**: User registration/login, JWT + API key authentication, BCrypt hashing, per-user job isolation, role-based access, and rate limiting.
- **Phase 8 (Done)**: Additional automated acceptance/repository/concurrency tests, production Dockerfiles, full 6-service `docker-compose.yml` (`--scale worker=2`), and GitHub Actions CI/CD.
- **Phase 9 (Done)**: Reproducible k6 load testing, verified scaling & crash-recovery benchmarks, ADRs, API docs, and final documentation.
