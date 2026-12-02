-- Recurring Cron Schedule Support for Scheduled Jobs

ALTER TABLE scheduled_jobs
    ADD COLUMN cron_expression VARCHAR(100),
    ADD COLUMN run_count BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN last_triggered_at TIMESTAMPTZ;

CREATE INDEX idx_scheduled_jobs_cron ON scheduled_jobs (cron_expression)
    WHERE cron_expression IS NOT NULL;
