# ADR 0002: PostgreSQL as State Authority with Transactional Outbox

## Status
Accepted

## Context
When accepting a job via `POST /api/v1/jobs`, publishing directly to RabbitMQ inside a database transaction creates a classic **dual-write problem**:
- If RabbitMQ publish happens before commit and the DB transaction rolls back, workers receive a phantom job ID.
- If RabbitMQ is briefly unreachable after DB commit, the job row exists in PostgreSQL (`QUEUED`) but is never delivered to any worker.

## Decision
Use **PostgreSQL 16** (with Flyway `V1`–`V5` and `ddl-auto: validate`) as the single source of truth for job state, and implement the **Transactional Outbox** pattern:
1. Within a single `@Transactional` boundary in `JobService`, TaskMesh inserts:
   - The `jobs` row (`QUEUED`)
   - An initial `job_events` row
   - A scoped `idempotency_records` row (if `Idempotency-Key` is provided)
   - An `outbox_events` row (`PENDING`)
2. After transaction commit (`@TransactionalEventListener(AFTER_COMMIT)`), `OutboxPublisher` immediately hands off `dispatchById` to a bounded asynchronous executor (`outbox-dispatch-*`, 2–4 threads) so the HTTP thread releases its outer JDBC connection back to HikariCP before the `REQUIRES_NEW` outbox transaction begins (preventing connection-pool exhaustion under `>= 10` concurrent writers).
3. A fallback `@Scheduled` poller (`OutboxDispatcher.dispatchDueBatch()`, draining up to 10 batches per tick) claims overdue `PENDING` rows with PostgreSQL `FOR UPDATE SKIP LOCKED` so missed or interrupted events recover automatically.

## Consequences
- **Positive**: Zero dual-write inconsistency; zero lost jobs during transient RabbitMQ restarts; `idempotency_records` prevents duplicate job creation on client HTTP retries.
- **Negative**: Adds one extra `outbox_events` write per job submission and small schema/maintenance overhead (cleanable after publish).
