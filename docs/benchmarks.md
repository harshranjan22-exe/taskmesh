# TaskMesh Performance & Reliability Benchmarks

All metrics below were measured directly against the live full-stack Docker Compose deployment (`postgres`, `rabbitmq`, `redis`, `api`, `worker`, `frontend` Nginx reverse proxy) using `grafana/k6:latest` and PostgreSQL timestamp queries. No results were extrapolated or fabricated.

---

## 1. Test Hardware & Environment

| Component | Details |
| :--- | :--- |
| **Host OS / Runtime** | Windows + Docker Desktop (`x86_64`, Docker Server `29.10.1`) |
| **Compute Allocated to Docker** | `12` vCPUs, `8,175,505,408` bytes (~`7.61 GiB` RAM) |
| **Load Generator** | `grafana/k6:latest` running inside `taskmesh-network` targeting `http://frontend` (`nginx:1.27-alpine` -> `api:8080`) |
| **Database & Broker** | PostgreSQL `16-alpine`, RabbitMQ `3.13-management-alpine`, Redis `7-alpine` |
| **Worker Configuration** | `WORKER_CONCURRENCY=2`, `WORKER_MAX_CONCURRENCY=5`, `WORKER_PREFETCH=10` per worker replica |
| **Lease & Recovery Settings** | `lease-duration-seconds=60`, `stale-threshold-seconds=30`, `heartbeat-interval-ms=5000`, `lease-recovery.poll-interval-ms=5000` |
| **Rate-Limit Note** | During single-user k6 bursts only, `RATE_LIMIT_REQUESTS_PER_MINUTE` was set to `10000` (with Redis `RateLimitFilter` remaining enabled) so the test measured backend engine throughput rather than the intentional `120 req/min` default rate guard. Default `.env` (`120 req/min`) was restored immediately afterward. |
| **Measurement Date (UTC)** | `2026-12-02T08:12:46Z` (`load-tests/results/latest-benchmark.json`) |

---

## 2. Engineering Bottleneck Discovered & Fixed via Load Testing

During the initial `VUS=10` k6 burst test, submissions stalled after the first 10 requests and timed out after `30,000 ms` with:

```text
HikariPool-1 - Connection is not available, request timed out after 30000ms (total=10, active=10, idle=0, waiting=16)
```

**Root Cause**: `OutboxPublisher.onOutboxQueued()` ran synchronously inside Spring's `@TransactionalEventListener(phase = AFTER_COMMIT)` while the HTTP request thread still held its first JDBC connection (`JpaTransactionManager` releases the connection in `afterCompletion`, after `afterCommit` returns). Inside `onOutboxQueued()`, `OutboxDispatcher.dispatchById()` opened a second `REQUIRES_NEW` connection. With 10 concurrent callers and default `HikariPool` size `10`, all 10 threads deadlocked waiting for a second connection.

**Resolution**:
1. Updated `OutboxPublisher.java` to dispatch `dispatchById()` asynchronously via a bounded daemon `ThreadPoolExecutor` (`2–4` threads, queue capacity `1024`), releasing the HTTP request's DB connection immediately.
2. Configured `spring.datasource.hikari.maximum-pool-size: 20` on the `api` profile (`application-api.yml`).
3. Allowed the fallback poller (`pollAndPublish()`) to drain up to `10` outbox batches per tick instead of `1`.

After applying this fix, all **700+** benchmark HTTP submissions completed with **0.00% failed requests (`http_req_failed = 0`)**.

---

## 3. Worker Scaling Behaviour (Sustained Handler Workload)

**Workload**: `200` `TEXT_PROCESSING` (`UPPERCASE`) jobs per run (`PRIORITY=MEDIUM`, `payload.delayMs=100` ms simulated handler work), submitted by `10` k6 Virtual Users (`shared-iterations`).

| Worker Replicas (Consumers) | Jobs Completed | Submit Rate (req/s) | HTTP Fail Rate | Submit Avg / p95 (ms) | Total Drain Window (s) | Processing Throughput (jobs/s) | Worker Exec Avg / p95 (ms) | E2E Latency Avg / p95 (ms) | Peak RabbitMQ Queue Depth |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **1 worker** (`2` consumers) | 200 / 200 | 144.40 | 0% | 66.79 / 113.07 | 9.787 | **20.44** | 111.47 / 124.00 | 5182.38 / 8264.72 | **160** |
| **2 workers** (`4` consumers) | 200 / 200 | 194.67 | 0% | 49.65 / 81.59 | 5.447 | **36.72** (`1.80x`) | 113.33 / 123.05 | 2761.11 / 4277.24 | **122** |
| **4 workers** (`8` consumers) | 200 / 200 | 117.35 | 0% | 82.59 / 169.87 | 3.959 | **50.52** (`2.47x`) | 123.73 / 150.05 | 1748.53 / 2384.50 | **11** |

### Key Takeaways
- Scaling from **1 -> 2 -> 4 worker replicas** cut total queue drain time from **9.787s -> 5.447s -> 3.959s** and lowered E2E p95 latency from **8,264.72 ms -> 2,384.50 ms** (**3.47x** improvement).
- Peak RabbitMQ queue backlog dropped sharply from **160** queued messages (1 worker) to **11** queued messages (4 workers) because 8 parallel consumers drained messages almost as fast as the outbox dispatched them.
- Scaling from 2 -> 4 replicas exhibits realistic sub-linear diminishing returns (`2.47x` vs `4x`) on a single 12-vCPU Docker host shared across PostgreSQL, RabbitMQ, Redis, Nginx, API, and 4 JVMs, alongside slightly higher per-job worker execution overhead (`111 ms` -> `123 ms`).

---

## 4. Zero-Delay Burst Throughput (4 Workers)

**Workload**: `300` `TEXT_PROCESSING` (`UPPERCASE`) jobs (`delayMs=0`, `PRIORITY=MEDIUM`), submitted concurrently by `15` k6 Virtual Users.

| Metric | Measured Result |
| :--- | :--- |
| **Completed / Total Submitted** | `300 / 300` (`0` failed HTTP requests, `0` non-completed jobs) |
| **Job Submission Throughput (k6)** | **`204.15 req/s`** (`submitWindowSec = 1.421 s`) |
| **HTTP Submit Latency (Avg / p95)** | `70.75 ms` / `145.16 ms` |
| **Job Processing Throughput** | **`87.85 jobs/s`** (`totalDrainSec = 3.415 s`) |
| **Worker Handler Execution (Avg / p95)** | `21.68 ms` / `49.05 ms` |
| **End-to-End Job Latency (Avg / p95)** | `1428.05 ms` / `2121.06 ms` |
| **Sampled Queue Backlog Peak** | `0` (consumed faster than the `250 ms` `/api/v1/queues` sampling interval) |

---

## 5. Worker Crash & Failure Recovery Test

**Workload**: With `2` healthy workers running, submitted a `HIGH`-priority `TEXT_PROCESSING` job with `delayMs=6000` (`6s`), waited until PostgreSQL showed `status='PROCESSING'` and inspected `lease_owner`, then immediately executed `docker kill` on that owning container.

| Telemetry Field | Measured Value |
| :--- | :--- |
| **Job ID** | `b5ada103-2fb7-4b55-8a56-ce185b42fe69` |
| **Killed Worker Container** | `taskmesh-worker-1` (`worker-7077bb8b5aa1-6675f09c`) |
| **Surviving Recovery Worker** | `taskmesh-worker-2` (`worker-385bb102dddc-46d346c8`) |
| **Total Attempts / Final Status** | `attemptCount = 2`, `status = COMPLETED` |
| **Total Failure Recovery Duration (`T_completed - T_kill`)** | **`68.44 seconds`** |

*Breakdown*: `lease-duration-seconds` (`60s`) + `lease-recovery.poll-interval-ms` (`5s` tick) + re-execution (`6s`) + status polling aligns cleanly with the `68.44s` observed recovery time, with zero duplicate completion.

---

## 6. How to Reproduce

Ensure the full Docker Compose stack is running (`docker compose up -d --scale worker=2 --wait`), then execute the benchmark harness from `c:\taskmesh`:

```powershell
powershell -ExecutionPolicy Bypass -File .\load-tests\run-benchmarks.ps1
```

Raw output is saved to `load-tests/results/latest-benchmark.json`, and standalone k6 runs can be launched directly via:

```powershell
Get-Content -Raw .\load-tests\k6\job-throughput.js | docker run --rm -i --network taskmesh-network `
  -e BASE_URL=http://frontend -e VUS=10 -e ITERATIONS=100 -e JOB_DELAY_MS=50 grafana/k6:latest run -
```
