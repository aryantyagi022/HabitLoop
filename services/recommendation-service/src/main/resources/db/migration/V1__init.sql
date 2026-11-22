CREATE TABLE recommendations (
    id                  UUID PRIMARY KEY,
    tenant_id           UUID          NOT NULL,
    user_id             UUID          NOT NULL,
    activity_id         UUID          NOT NULL,
    activity_name       VARCHAR(120),
    type                VARCHAR(30)   NOT NULL,
    status              VARCHAR(15)   NOT NULL,
    title               VARCHAR(200)  NOT NULL,
    rationale           VARCHAR(1000) NOT NULL,
    confidence          DOUBLE PRECISION NOT NULL,
    current_frequency   VARCHAR(10),
    current_days        VARCHAR(80),
    current_time_of_day VARCHAR(5),
    suggested_frequency VARCHAR(10)   NOT NULL,
    suggested_days      VARCHAR(80),
    suggested_time      VARCHAR(5)    NOT NULL,
    evidence            TEXT,
    created_at          TIMESTAMPTZ   NOT NULL,
    updated_at          TIMESTAMPTZ   NOT NULL,
    decided_at          TIMESTAMPTZ
);
CREATE INDEX idx_reco_user ON recommendations (tenant_id, user_id, status);
-- At most one open suggestion per activity and type; regenerating refreshes it in place.
CREATE UNIQUE INDEX uq_reco_pending ON recommendations (activity_id, type) WHERE status = 'PENDING';
