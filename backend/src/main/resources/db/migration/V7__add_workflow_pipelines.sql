-- Workflow Pipelines & Multi-Step Job Chaining

CREATE TABLE workflows (
    id                 UUID PRIMARY KEY,
    user_id            UUID REFERENCES users (id),
    name               VARCHAR(150) NOT NULL,
    status             VARCHAR(20)  NOT NULL,
    total_steps        INTEGER      NOT NULL,
    current_step_index INTEGER      NOT NULL DEFAULT 0,
    steps              JSONB        NOT NULL,
    shared_context     JSONB        NOT NULL DEFAULT '{}'::jsonb,
    error_message      TEXT,
    created_at         TIMESTAMPTZ  NOT NULL,
    updated_at         TIMESTAMPTZ  NOT NULL,
    completed_at       TIMESTAMPTZ,
    CONSTRAINT chk_workflows_total_steps CHECK (total_steps >= 1 AND total_steps <= 20)
);

CREATE INDEX idx_workflows_user_created ON workflows (user_id, created_at DESC);

ALTER TABLE jobs
    ADD COLUMN workflow_id UUID REFERENCES workflows (id),
    ADD COLUMN workflow_step_index INTEGER;

CREATE INDEX idx_jobs_workflow ON jobs (workflow_id, workflow_step_index)
    WHERE workflow_id IS NOT NULL;
