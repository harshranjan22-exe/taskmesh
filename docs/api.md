# TaskMesh REST API Reference

Base URL:
- Direct API: `http://localhost:8080`
- Via Docker Compose Nginx proxy: `http://localhost:3000` (proxies `/api/*` and `/actuator/*` to `api:8080`)
- Interactive OpenAPI / Swagger UI (when running `api` profile): `http://localhost:8080/swagger-ui.html`
- OpenAPI JSON spec: `http://localhost:8080/v3/api-docs`

---

## Authentication

All `/api/v1/**` endpoints require authentication except `/api/v1/auth/register` and `/api/v1/auth/login`.

1. **Bearer JWT** (`Authorization: Bearer <accessToken>`): Obtained from `POST /api/v1/auth/register` or `POST /api/v1/auth/login`.
2. **API Key** (`X-API-Key: tm_<secret>`): Generated from `POST /api/v1/api-keys`.

### Ownership & Roles
- `USER` accounts can view, retry, cancel, and inspect attempts only for jobs and scheduled jobs they created (`403 Forbidden` on cross-user access).
- `ADMIN` accounts can inspect jobs across all users.

---

## Rate Limiting & Error Format

API endpoints under `/api/v1/**` enforce a Redis-backed fixed-window rate limit (default `120` requests/minute per authenticated user or client IP, falling back to an in-memory counter if Redis is unavailable).

Response headers:
- `X-RateLimit-Limit`
- `X-RateLimit-Remaining`

All error responses return a consistent JSON structure:

```json
{
  "timestamp": "2026-12-02T07:19:03.251820067Z",
  "status": 400,
  "error": "Bad Request",
  "message": "Malformed request body or invalid enum value",
  "path": "/api/v1/jobs",
  "fieldErrors": null
}
```

Common HTTP status codes:
- `200 OK` / `201 Created`: Success
- `400 Bad Request` / `422 Unprocessable Entity`: Validation or malformed enum/JSON payload
- `401 Unauthorized`: Missing, expired, or invalid credentials
- `403 Forbidden`: Accessing another user's resource
- `404 Not Found`: Unknown ID
- `409 Conflict`: Invalid state transition or idempotency key payload mismatch
- `429 Too Many Requests`: Per-minute rate limit exceeded

---

## Endpoints

### Authentication & Profile
| Method | Path | Auth | Description |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/auth/register` | Public | Register a new `USER` account and receive a JWT (`accessToken`). |
| `POST` | `/api/v1/auth/login` | Public | Authenticate with email + password and receive a JWT (`accessToken`). |
| `GET` | `/api/v1/auth/me` | Required | Return the current authenticated user's profile (`id`, `email`, `name`, `role`). |

### API Keys
| Method | Path | Auth | Description |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/api-keys` | Required | Create a new `tm_` prefixed API key (`rawKey` is returned **once**). |
| `GET` | `/api/v1/api-keys` | Required | List the authenticated user's API keys (metadata + `keyPrefix`, never the raw secret). |
| `POST` | `/api/v1/api-keys/{id}/revoke` | Required | Revoke an API key by ID. |
| `DELETE` | `/api/v1/api-keys/{id}` | Required | Revoke an API key by ID (HTTP `DELETE` alias). |

### Jobs
| Method | Path | Query / Headers | Description |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/jobs` | Header: `Idempotency-Key` (optional) | Submit a background job (`REPORT_GENERATION`, `DOCUMENT_INTELLIGENCE`, `PDF_GENERATION`, `DATA_CLEANING`, `EMAIL_NOTIFICATION`, `IMAGE_PROCESSING`, `WEBHOOK_DELIVERY`, `TEXT_PROCESSING`) with priority (`HIGH`, `MEDIUM`, `LOW`). Report jobs also support `notifyWebhookUrl` for automatic completion webhooks. |
| `GET` | `/api/v1/jobs` | `status`, `priority`, `type`, `search`, `page` (`0`), `size` (`20`, max `100`) | List paginated jobs scoped to the current user (or all for `ADMIN`). |
| `GET` | `/api/v1/jobs/{id}` | — | Retrieve full job details, payload/result JSON, and `JobEvent` state history. |
| `GET` | `/api/v1/jobs/{id}/artifact` | — | Download the generated binary/text artifact (`application/pdf`, `text/csv`, `image/png`, `image/jpeg`, `text/plain`) for a `COMPLETED` job. |
| `POST` | `/api/v1/jobs/{id}/retry` | — | Manually re-queue an eligible `FAILED` or `DEAD` job (`409` for `COMPLETED`). |
| `POST` | `/api/v1/jobs/{id}/cancel` | — | Cancel an eligible non-terminal job. |
| `GET` | `/api/v1/jobs/{id}/attempts` | — | Retrieve execution attempt history (`workerId`, `status`, `durationMs`, errors). |

#### Example Job Submission Payload
```json
{
  "type": "TEXT_PROCESSING",
  "priority": "HIGH",
  "maxAttempts": 3,
  "payload": {
    "operation": "UPPERCASE",
    "text": "hello taskmesh"
  }
}
```

### Scheduled Jobs
| Method | Path | Query Params | Description |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/scheduled-jobs` | — | Schedule a one-time job (`scheduledFor`) or recurring job (`cronExpression`, 6-field Spring cron). |
| `GET` | `/api/v1/scheduled-jobs` | `status`, `page` (`0`), `size` (`20`, max `100`) | List paginated scheduled jobs for the authenticated user. |
| `GET` | `/api/v1/scheduled-jobs/{id}` | — | Retrieve a single scheduled job and linked `triggeredJobId` once fired. |
| `POST` | `/api/v1/scheduled-jobs/{id}/cancel` | — | Cancel a `SCHEDULED` job before `runAt` triggers. |

### Monitoring, Queues & Workers
| Method | Path | Description |
| :--- | :--- | :--- |
| `GET` | `/api/v1/dashboard/stats` | Aggregated totals (completed, failed, dead, queued, processing, active workers, average/p95 durations, recent activity). Cached in Redis (`5s` TTL). |
| `GET` | `/api/v1/queues` | RabbitMQ queue depths and active consumer counts for `high`, `medium`, `low`, and `dlq`. |
| `GET` | `/api/v1/workers` | Registered workers ordered by latest heartbeat (`UP`, `STALE`, `STOPPED`, `concurrency`, `processedCount`). |
| `GET` | `/api/v1/workers/{id}` | Detailed status for a single worker instance. |

### Workflow Pipelines & Real-Time SSE
| Method | Path | Description |
| :--- | :--- | :--- |
| `POST` | `/api/v1/workflows` | Create and start a multi-step durable workflow pipeline (each step executes on workers and passes context to the next step). |
| `GET` | `/api/v1/workflows` | List paginated workflow pipelines owned by the authenticated user. |
| `GET` | `/api/v1/workflows/{id}` | Retrieve a workflow pipeline along with all triggered step jobs and shared context. |
| `GET` | `/api/v1/stream/events` | Subscribe to real-time `text/event-stream` (`taskmesh-update`) job and workflow events pushed over Redis Pub/Sub. |
