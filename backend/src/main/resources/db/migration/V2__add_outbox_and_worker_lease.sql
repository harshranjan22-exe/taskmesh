-- Phase 3: Transactional Outbox and Worker Lease Tracking

ALTER TABLE jobs
    ADD COLUMN lease_owner       VARCHAR(100),
    ADD COLUMN lease_expires_at  TIMESTAMPTZ;

CREATE INDEX idx_jobs_processing_lease ON jobs (status, lease_expires_at)
    WHERE status = 'PROCESSING';

CREATE TABLE outbox_events (
    id               UUID PRIMARY KEY,
    aggregate_type   VARCHAR(50)  NOT NULL,
    aggregate_id     UUID         NOT NULL,
    event_type       VARCHAR(50)  NOT NULL,
    routing_key      VARCHAR(100) NOT NULL,
    payload          JSONB        NOT NULL,
    status           VARCHAR(20)  NOT NULL,
    attempts         INTEGER      NOT NULL DEFAULT 0,
    next_attempt_at  TIMESTAMPTZ  NOT NULL,
    last_error       TEXT,
    created_at       TIMESTAMPTZ  NOT NULL,
    published_at     TIMESTAMPTZ,
    CONSTRAINT chk_outbox_attempts CHECK (attempts >= 0)
);

CREATE INDEX idx_outbox_pending ON outbox_events (status, next_attempt_at)
    WHERE status = 'PENDING';
