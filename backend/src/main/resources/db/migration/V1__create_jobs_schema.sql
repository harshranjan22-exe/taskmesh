-- Phase 2: Core Job Processing Schema (jobs, job_attempts, job_events)

CREATE TABLE jobs (
    id              UUID PRIMARY KEY,
    type            VARCHAR(50)  NOT NULL,
    status          VARCHAR(30)  NOT NULL,
    priority        VARCHAR(20)  NOT NULL,
    payload         JSONB        NOT NULL,
    max_attempts    INTEGER      NOT NULL DEFAULT 3,
    attempt_count   INTEGER      NOT NULL DEFAULT 0,
    result          JSONB,
    last_error      TEXT,
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    started_at      TIMESTAMPTZ,
    completed_at    TIMESTAMPTZ,
    cancelled_at    TIMESTAMPTZ,
    CONSTRAINT chk_jobs_max_attempts CHECK (max_attempts >= 1 AND max_attempts <= 20),
    CONSTRAINT chk_jobs_attempt_count CHECK (attempt_count >= 0)
);

CREATE INDEX idx_jobs_status ON jobs (status);
CREATE INDEX idx_jobs_priority ON jobs (priority);
CREATE INDEX idx_jobs_status_priority ON jobs (status, priority);
CREATE INDEX idx_jobs_created_at ON jobs (created_at DESC);

CREATE TABLE job_attempts (
    id              UUID PRIMARY KEY,
    job_id          UUID         NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    attempt_number  INTEGER      NOT NULL,
    status          VARCHAR(30)  NOT NULL,
    worker_id       VARCHAR(100),
    started_at      TIMESTAMPTZ  NOT NULL,
    finished_at     TIMESTAMPTZ,
    duration_ms     BIGINT,
    error_code      VARCHAR(100),
    error_message   TEXT,
    output          JSONB,
    created_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_job_attempts_job_number UNIQUE (job_id, attempt_number),
    CONSTRAINT chk_job_attempts_number CHECK (attempt_number >= 1)
);

CREATE INDEX idx_job_attempts_job_id ON job_attempts (job_id, attempt_number);

CREATE TABLE job_events (
    id              UUID PRIMARY KEY,
    job_id          UUID         NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    from_status     VARCHAR(30),
    to_status       VARCHAR(30)  NOT NULL,
    event_type      VARCHAR(50)  NOT NULL,
    message         TEXT,
    created_at      TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_job_events_job_id ON job_events (job_id, created_at);
