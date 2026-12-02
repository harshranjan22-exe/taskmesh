# TaskMesh — Full-Stack Automation Studio & Distributed Job Engine

TaskMesh is a production-ready **Automation Studio & Distributed Background Job Platform** built with **Java 21**, **Spring Boot 3.4**, **PostgreSQL 16**, **RabbitMQ 3.13**, **Redis 7**, **Mailpit SMTP**, and **React + TypeScript + Tailwind CSS**.

### Key Capabilities
- **Automation Studio (`/`)**:
  - **Reports & CSV Analytics (`REPORT_GENERATION`)**: Upload or paste CSV/JSON datasets, compute per-column stats & category breakdowns asynchronously, download `.csv` reports, and trigger automatic webhook alerts (`notifyWebhookUrl`).
  - **PDF Invoices & Docs (`PDF_GENERATION`)**: Build structured multi-item PDF invoices with taxes and totals via OpenPDF and download genuine `.pdf` files (`/api/v1/jobs/{id}/artifact`).
  - **Data Cleaner / CSV ETL (`DATA_CLEANING`)**: Deduplicate records, trim whitespace, normalize emails, drop invalid rows, score dataset quality, and export clean CSVs.
  - **Image Studio (`IMAGE_PROCESSING`)**: Resize images, apply grayscale filters, and convert PNG/JPEG assets asynchronously with Java `ImageIO`.
  - **Transactional Emails & Webhooks (`EMAIL_NOTIFICATION` / `WEBHOOK_DELIVERY`)**: Dispatch SMTP emails (captured live in Mailpit inbox at `http://localhost:8025` or real SMTP servers) and HTTP/HTTPS webhooks with retryable vs non-retryable classification.
  - **Workflow Pipelines (`/api/v1/workflows`)**: Orchestrate durable multi-step pipelines (e.g., *Clean CSV -> Generate PDF -> Email Receipt with PDF -> Webhook*) passing step context automatically across workers.
  - **Document Intelligence & PDF Reader (`DOCUMENT_INTELLIGENCE`)**: Extract text from uploaded `.pdf` files or long text, detect keywords, entities & action items, and generate summaries offline or via optional Gemini/OpenAI API key.
  - **Real-Time Live Updates (`/api/v1/stream/events`)**: Server-Sent Events (SSE) pushed from scaled workers through Redis Pub/Sub to update the UI instantaneously without polling.
  - **Text Processing (`TEXT_PROCESSING`)**: Word frequencies, casing/reversals, and SHA-256 digests.
- **Distributed Engine & Console**: Prioritized RabbitMQ queues (`HIGH` / `MEDIUM` / `LOW`), transactional outbox delivery, exponential-backoff retries, DLQ isolation, worker heartbeats & stale lease recovery, **one-time & recurring cron schedules** (Flyway `V1`–`V7`), JWT + API key authentication, Redis rate limiting, and horizontal `--scale worker=N` scaling.

---

## Architecture Overview

```mermaid
flowchart LR
    Browser["Browser / API Client (:3000)"] -->|"Static SPA + /api/* + /actuator/*"| Frontend["frontend (Nginx Alpine)"]
    Frontend -->|"Reverse proxy"| Api["api (Spring Boot - api profile)"]
    Api -->|"State & Outbox (Flyway V1-V7)"| Postgres["postgres (PostgreSQL 16)"]
    Api -->|"Priority Queues & DLX"| RabbitMQ["rabbitmq (RabbitMQ 3.13)"]
    Api -->|"Rate Limits & Stats Cache"| Redis["redis (Redis 7)"]
    Worker1["worker-1 (worker profile)"] -->|"Manual Ack Consume"| RabbitMQ
    Worker1 -->|"Leases & Heartbeats"| Postgres
    Worker2["worker-2 (worker profile)"] -->|"Manual Ack Consume"| RabbitMQ
    Worker2 -->|"Leases & Heartbeats"| Postgres
```

- **API Server (`api` profile)**: Secured REST control plane (`/api/v1/**`), transactional outbox publisher, retry scheduler, lease recovery scheduler, one-time job scheduler, OpenAPI UI, and Redis fixed-window rate limiter.
- **Workers (`worker` profile)**: Headless consumer nodes that register in PostgreSQL, emit heartbeats, process jobs concurrently across `HIGH` / `MEDIUM` / `LOW` queues, enforce execution timeouts, and recover safely when killed.
- **Dashboard (`frontend`)**: React + TypeScript application featuring **Report Studio** (`/`), Jobs Explorer (`/jobs`), System Overview (`/overview`), Worker Monitor (`/workers`), Failed Jobs (`/failed`), Queue Monitor (`/queues`), API Keys (`/api-keys`), and Settings (`/settings`).

---

## Quick Start (Docker Compose)

### Prerequisites
- Docker Desktop / Docker Engine with Compose v2

### 1. Configure Environment
```powershell
Copy-Item .env.example .env
```

### 2. Start the Full Stack (with 2 Scaled Workers)
```powershell
docker compose up -d --build --scale worker=2 --wait
docker compose ps
```

### 3. Access Services
| Service | URL | Notes |
| :--- | :--- | :--- |
| **Automation Studio UI** | `http://localhost:3000` | React UI + `/api/*` Nginx proxy |
| **Backend REST API** | `http://localhost:8080` | Direct Spring Boot API |
| **Swagger / OpenAPI UI** | `http://localhost:8080/swagger-ui.html` | Interactive API explorer |
| **Mailpit Email Inbox** | `http://localhost:8025` | Captures all `EMAIL_NOTIFICATION` jobs locally |
| **RabbitMQ Management** | `http://localhost:15672` | User/Pass from `.env` (`taskmesh`) |

To scale workers dynamically or tear down cleanly:
```powershell
docker compose up -d --scale worker=4
docker compose down
```

---

## Local Development (Without Containerizing App Processes)

1. Start backing infrastructure only:
   ```powershell
   docker compose up -d postgres rabbitmq redis
   ```
2. Run the API server (`backend/`):
   ```powershell
   Set-Location backend
   .\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=api"
   ```
3. Run one or more headless workers (`backend/`):
   ```powershell
   .\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=worker"
   ```
4. Build or run the frontend (`frontend/`, Node 22+):
   ```powershell
   Set-Location frontend
   npm ci
   npm run dev
   ```

---

## Automated Testing

Backend tests use **JUnit 5**, **Spring Boot Test**, and **Testcontainers** (PostgreSQL, RabbitMQ, Redis) covering unit logic, controllers, repositories, acceptance scenarios, idempotency, retries/DLQ, lease recovery, multi-worker concurrency, security isolation, and headless worker startup:

```powershell
Set-Location backend
.\mvnw.cmd test
```

Latest verified suite: **`61 / 61` tests passing (`0` failures, `0` skipped)**.

Frontend type-checking and production bundle verification:
```powershell
Set-Location frontend
npm run build
```

CI/CD runs backend tests, frontend builds, and Docker Compose validation on pushes/PRs to `main` via [`.github/workflows/ci.yml`](.github/workflows/ci.yml).

---

## Load Testing & Verified Benchmark Summary

Reproducible k6 scripts and benchmark automation live under [`load-tests/`](load-tests/run-benchmarks.ps1):

```powershell
powershell -ExecutionPolicy Bypass -File .\load-tests\run-benchmarks.ps1
```

Measured on Docker Desktop (`x86_64`, `12` vCPUs, `~7.61 GiB` RAM; zero-error k6 runs with full PostgreSQL timestamp aggregation):
- **Zero-delay burst (`300` jobs, `4` workers, `15` VUs)**: **`204.15 req/s`** submit throughput (`avg 70.75 ms`, `p95 145.16 ms`, `0%` errors), **`87.85 jobs/s`** processing throughput (`worker avg 21.68 ms`, `p95 49.05 ms`).
- **Worker scaling (`200` jobs @ `100 ms` handler work, `10` VUs)**:
  - `1` worker: **`20.44 jobs/s`**, peak queue backlog `160`, E2E `p95` `8,264.72 ms`
  - `2` workers: **`36.72 jobs/s`** (`1.80x`), peak queue backlog `122`, E2E `p95` `4,277.24 ms`
  - `4` workers: **`50.52 jobs/s`** (`2.47x`), peak queue backlog `11`, E2E `p95` `2,384.50 ms`
- **Crash & Lease Recovery (`docker kill taskmesh-worker-1` mid-flight)**: Recovered by surviving `taskmesh-worker-2` and reached `COMPLETED` on attempt `2` in **`68.44s`**.

See full methodology, hardware notes, and findings (including a HikariCP `AFTER_COMMIT` connection-pool deadlock uncovered and resolved during load testing) in [`docs/benchmarks.md`](docs/benchmarks.md).

---

## Documentation Index
- **System Architecture & Flows**: [`docs/architecture.md`](docs/architecture.md)
- **Database Schema & Indexes**: [`docs/database-design.md`](docs/database-design.md)
- **REST API Reference**: [`docs/api.md`](docs/api.md)
- **Load Tests & Benchmarks**: [`docs/benchmarks.md`](docs/benchmarks.md)
- **Architecture Decision Records**:
  - [`0001 — Modular Monolith & Spring Profiles`](docs/adr/0001-modular-monolith-and-profiles.md)
  - [`0002 — PostgreSQL & Transactional Outbox`](docs/adr/0002-rabbitmq-outbox-atomicity.md)
  - [`0003 — RabbitMQ Priority Queues, Retries, DLQ & Leases`](docs/adr/0003-rabbitmq-priority-dlq-and-leases.md)
  - [`0004 — Redis Rate Limiting & Stats Caching`](docs/adr/0004-redis-cache-and-rate-limiting.md)
