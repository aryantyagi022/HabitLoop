CREATE TABLE activities (
    id               UUID PRIMARY KEY,
    tenant_id        UUID         NOT NULL,
    user_id          UUID         NOT NULL,
    name             VARCHAR(80)  NOT NULL,
    description      VARCHAR(500),
    category         VARCHAR(32)  NOT NULL,
    frequency        VARCHAR(16)  NOT NULL,
    days_of_week     VARCHAR(64)  NOT NULL,
    preferred_time   TIME         NOT NULL,
    duration_minutes INT          NOT NULL,
    target_value     NUMERIC(12,2),
    target_unit      VARCHAR(16),
    timezone         VARCHAR(64)  NOT NULL,
    challenge_id     UUID,
    active           BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at       TIMESTAMPTZ  NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_activities_owner ON activities(tenant_id, user_id);

CREATE TABLE activity_logs (
    id              UUID PRIMARY KEY,
    tenant_id       UUID          NOT NULL,
    user_id         UUID          NOT NULL,
    activity_id     UUID          NOT NULL REFERENCES activities(id) ON DELETE CASCADE,
    log_date        DATE          NOT NULL,
    status          VARCHAR(16)   NOT NULL,
    value           NUMERIC(12,2),
    note            VARCHAR(500),
    source          VARCHAR(16)   NOT NULL,
    source_event_id VARCHAR(64),
    hour_of_day     INT           NOT NULL,
    logged_at       TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_log_per_day UNIQUE (activity_id, log_date)
);
CREATE INDEX idx_logs_owner_date ON activity_logs(tenant_id, user_id, log_date);

-- Inbox table: makes the SQS consumer idempotent (SQS is at-least-once delivery)
CREATE TABLE processed_events (
    event_id     VARCHAR(64) PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
