-- Phase 5: Worker Monitoring, Heartbeats, and One-Time Scheduled Jobs

CREATE TABLE workers (
    id                 VARCHAR(100) PRIMARY KEY,
    hostname           VARCHAR(150) NOT NULL,
    status             VARCHAR(20)  NOT NULL,
    concurrency        INTEGER      NOT NULL,
    active_jobs        INTEGER      NOT NULL DEFAULT 0,
    processed_count    BIGINT       NOT NULL DEFAULT 0,
    failed_count       BIGINT       NOT NULL DEFAULT 0,
    last_heartbeat_at  TIMESTAMPTZ  NOT NULL,
    started_at         TIMESTAMPTZ  NOT NULL,
    stopped_at         TIMESTAMPTZ,
    updated_at         TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_workers_status_heartbeat ON workers (status, last_heartbeat_at);

CREATE TABLE scheduled_jobs (
    id                UUID PRIMARY KEY,
    job_type          VARCHAR(50) NOT NULL,
    priority          VARCHAR(20) NOT NULL,
    payload           JSONB       NOT NULL,
    max_attempts      INTEGER     NOT NULL DEFAULT 3,
    scheduled_for     TIMESTAMPTZ NOT NULL,
    status            VARCHAR(20) NOT NULL,
    triggered_job_id  UUID        REFERENCES jobs (id),
    created_at        TIMESTAMPTZ NOT NULL,
    updated_at        TIMESTAMPTZ NOT NULL,
    triggered_at      TIMESTAMPTZ,
    cancelled_at      TIMESTAMPTZ,
    CONSTRAINT chk_scheduled_jobs_max_attempts CHECK (max_attempts >= 1 AND max_attempts <= 20)
);

CREATE INDEX idx_scheduled_jobs_due ON scheduled_jobs (status, scheduled_for)
    WHERE status = 'SCHEDULED';
