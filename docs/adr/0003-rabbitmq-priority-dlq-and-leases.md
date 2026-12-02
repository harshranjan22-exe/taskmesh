# ADR 0003: RabbitMQ Priority Queues, Delayed DB Retries, DLQ Isolation & Worker Leases

## Status
Accepted

## Context
Long-running background jobs can fail transiently (network timeouts, temporary downstream errors), permanently (invalid payloads), or mid-execution (worker OOM or `SIGKILL`). Relying purely on basic `basicNack(requeue=true)` in RabbitMQ causes tight spin loops on poison pills, no exponential backoff, and poor observability.

## Decision
Combine **RabbitMQ priority queues**, **database-backed retry scheduling**, **DLX/DLQ isolation**, and **time-bounded worker leases**:
1. **Priority Routing**: Separate `HIGH`, `MEDIUM`, and `LOW` RabbitMQ queues under `taskmesh.jobs.exchange` with priority consumer configuration so urgent work is not starved by bulk `LOW` jobs.
2. **Exponential Backoff in PostgreSQL**: On retryable failures (`RetryableJobException` / unexpected runtime error while `attemptCount < maxAttempts`), `RetryScheduler` transitions the job to `RETRY_SCHEDULED` with `next_retry_at = now + min(initialDelay * multiplier^(attempt-1), maxDelay)` and re-dispatches when due.
3. **DLQ Isolation**: Exhausted retries (`attemptCount >= maxAttempts`) or permanent errors (`NonRetryableJobException`) transition the job to `DEAD` and route an explicit dead-letter message to `taskmesh.jobs.dlq` via `taskmesh.jobs.dlx`.
4. **Lease & Stale Recovery**: Workers register in `workers` (`WorkerHeartbeatService` every 5s) and claim jobs atomically with `lease_owner` and `lease_expires_at` (`60s`). On worker crashes, `LeaseRecoveryScheduler` marks silent workers `STALE` after `30s` and re-queues expired `PROCESSING` jobs safely while closing stale `RUNNING` attempts (`TIMED_OUT`) and fencing stale completions.

## Consequences
- **Positive**: Complete audit history (`job_attempts` + `job_events`), deterministic backoff without RabbitMQ delayed-message plugins, and guaranteed crash recovery.
- **Trade-off**: Crash recovery worst-case latency is bounded by `lease-duration-seconds` (`60s`) + `lease-recovery.poll-interval-ms` (`5s`) by default to avoid false-positive reassignment during slow jobs. These thresholds are fully configurable in `application.yml`.
