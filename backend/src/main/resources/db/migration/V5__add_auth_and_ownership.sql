-- Phase 7: Users, API Keys, and Job Ownership

CREATE TABLE users (
    id             UUID PRIMARY KEY,
    email          VARCHAR(255) NOT NULL UNIQUE,
    name           VARCHAR(120) NOT NULL,
    password_hash  VARCHAR(255) NOT NULL,
    role           VARCHAR(30)  NOT NULL,
    enabled        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMPTZ  NOT NULL,
    updated_at     TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_users_email ON users (email);

CREATE TABLE api_keys (
    id            UUID PRIMARY KEY,
    user_id       UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name          VARCHAR(100) NOT NULL,
    key_prefix    VARCHAR(20)  NOT NULL,
    key_hash      VARCHAR(64)  NOT NULL UNIQUE,
    revoked       BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at    TIMESTAMPTZ  NOT NULL,
    last_used_at  TIMESTAMPTZ,
    revoked_at    TIMESTAMPTZ
);

CREATE INDEX idx_api_keys_user_id ON api_keys (user_id);

ALTER TABLE jobs
    ADD COLUMN user_id UUID REFERENCES users (id);

CREATE INDEX idx_jobs_user_id ON jobs (user_id);

ALTER TABLE scheduled_jobs
    ADD COLUMN user_id UUID REFERENCES users (id);

CREATE INDEX idx_scheduled_jobs_user_id ON scheduled_jobs (user_id);
