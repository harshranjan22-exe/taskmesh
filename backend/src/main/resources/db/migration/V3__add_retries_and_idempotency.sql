-- Phase 4: Automatic Retries, Dead-Letter Timestamps, and Idempotency Records

ALTER TABLE jobs
    ADD COLUMN next_retry_at    TIMESTAMPTZ,
    ADD COLUMN dead_at          TIMESTAMPTZ,
    ADD COLUMN idempotency_key  VARCHAR(128);

CREATE INDEX idx_jobs_retry_wait ON jobs (status, next_retry_at)
    WHERE status = 'RETRY_WAIT';

CREATE TABLE idempotency_records (
    id               UUID PRIMARY KEY,
    scope_key        VARCHAR(100) NOT NULL DEFAULT 'anonymous',
    idempotency_key  VARCHAR(128) NOT NULL,
    request_hash     VARCHAR(64)  NOT NULL,
    job_id           UUID         NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    created_at       TIMESTAMPTZ  NOT NULL,
    expires_at       TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_idempotency_scope_key UNIQUE (scope_key, idempotency_key)
);

CREATE INDEX idx_idempotency_expires_at ON idempotency_records (expires_at);
