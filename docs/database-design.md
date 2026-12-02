# TaskMesh Database Design

PostgreSQL 16 is the single source of truth for TaskMesh job state. All schema changes are managed explicitly with **Flyway** migrations under `backend/src/main/resources/db/migration/`, and Hibernate is configured with `ddl-auto: validate`.

## Complete Normalized Schema (`V1` – `V7`)

```mermaid
erDiagram
    USERS ||--o{ API_KEYS : "owns"
    USERS ||--o{ JOBS : "submits"
    USERS ||--o{ SCHEDULED_JOBS : "schedules"
    JOBS ||--o{ JOB_ATTEMPTS : "has attempts"
    JOBS ||--o{ JOB_EVENTS : "records transitions"
    JOBS ||--o{ OUTBOX_EVENTS : "dispatches via outbox"
    JOBS ||--o{ IDEMPOTENCY_RECORDS : "deduplicates requests"
    SCHEDULED_JOBS |o--o| JOBS : "triggers"

    USERS {
        uuid id PK
        varchar email UK
        varchar name
        varchar password_hash
        varchar role
        boolean enabled
        timestamptz created_at
        timestamptz updated_at
    }

    API_KEYS {
        uuid id PK
        uuid user_id FK
        varchar name
        varchar key_prefix
        varchar key_hash UK
        boolean revoked
        timestamptz created_at
        timestamptz last_used_at
        timestamptz revoked_at
    }

    JOBS {
        uuid id PK
        uuid user_id FK
        varchar type
        varchar status
        varchar priority
        jsonb payload
        int max_attempts
        int attempt_count
        jsonb result
        text last_error
        varchar lease_owner
        timestamptz lease_expires_at
        timestamptz next_retry_at
        timestamptz dead_at
        varchar idempotency_key
        timestamptz created_at
        timestamptz updated_at
        timestamptz started_at
        timestamptz completed_at
        timestamptz cancelled_at
    }

    JOB_ATTEMPTS {
        uuid id PK
        uuid job_id FK
        int attempt_number
        varchar status
        varchar worker_id
        timestamptz started_at
        timestamptz finished_at
        bigint duration_ms
        varchar error_code
        text error_message
        jsonb output
        timestamptz created_at
    }

    JOB_EVENTS {
        uuid id PK
        uuid job_id FK
        varchar from_status
        varchar to_status
        varchar event_type
        text message
        timestamptz created_at
    }

    OUTBOX_EVENTS {
        uuid id PK
        varchar aggregate_type
        uuid aggregate_id
        varchar event_type
        varchar routing_key
        jsonb payload
        varchar status
        int attempts
        timestamptz next_attempt_at
        text last_error
        timestamptz created_at
        timestamptz published_at
    }

    IDEMPOTENCY_RECORDS {
        uuid id PK
        varchar scope_key
        varchar idempotency_key
        varchar request_hash
        uuid job_id FK
        timestamptz created_at
        timestamptz expires_at
    }

    WORKERS {
        varchar id PK
        varchar hostname
        varchar status
        int concurrency
        int active_jobs
        bigint processed_count
        bigint failed_count
        timestamptz last_heartbeat_at
        timestamptz started_at
        timestamptz stopped_at
        timestamptz updated_at
    }

    SCHEDULED_JOBS {
        uuid id PK
        uuid user_id FK
        varchar job_type
        varchar priority
        jsonb payload
        int max_attempts
        timestamptz scheduled_for
        varchar cron_expression
        bigint run_count
        timestamptz last_triggered_at
        varchar status
        uuid triggered_job_id FK
        timestamptz created_at
        timestamptz updated_at
        timestamptz triggered_at
        timestamptz cancelled_at
    }

    WORKFLOWS {
        uuid id PK
        uuid user_id FK
        varchar name
        varchar status
        int total_steps
        int current_step_index
        jsonb steps
        jsonb shared_context
        text error_message
        timestamptz created_at
        timestamptz updated_at
        timestamptz completed_at
    }
```

### All Flyway Migrations (`V1` – `V7`)
1. **`V1__create_jobs_schema.sql`**: `jobs`, `job_attempts`, `job_events`
2. **`V2__add_outbox_and_worker_lease.sql`**: `lease_owner`, `lease_expires_at`, `outbox_events`
3. **`V3__add_retries_and_idempotency.sql`**: `next_retry_at`, `dead_at`, `idempotency_key`, `idempotency_records`
4. **`V4__add_workers_and_scheduled_jobs.sql`**: `workers`, `scheduled_jobs`
5. **`V5__add_auth_and_ownership.sql`**: `users`, `api_keys`, `jobs.user_id`, `scheduled_jobs.user_id`
6. **`V6__add_recurring_cron_schedules.sql`**: `scheduled_jobs.cron_expression`, `run_count`, `last_triggered_at`
7. **`V7__add_workflow_pipelines.sql`**: `workflows`, `jobs.workflow_id`, `jobs.workflow_step_index`
