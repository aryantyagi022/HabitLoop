-- A user's link to a partner/wearable account
CREATE TABLE connections (
    id               UUID PRIMARY KEY,
    tenant_id        UUID         NOT NULL,
    user_id          UUID         NOT NULL,
    provider         VARCHAR(32)  NOT NULL,
    status           VARCHAR(16)  NOT NULL,
    external_user_id VARCHAR(128) NOT NULL,
    timezone         VARCHAR(64)  NOT NULL,
    webhook_secret   VARCHAR(128) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL,
    last_event_at    TIMESTAMPTZ,
    CONSTRAINT uq_connection UNIQUE (tenant_id, user_id, provider)
);
CREATE INDEX ix_connections_user ON connections (tenant_id, user_id);

-- Which partner metric feeds which habit, and what value counts as "done"
CREATE TABLE metric_mappings (
    id            UUID PRIMARY KEY,
    connection_id UUID          NOT NULL REFERENCES connections (id) ON DELETE CASCADE,
    metric        VARCHAR(32)   NOT NULL,
    activity_id   UUID          NOT NULL,
    activity_name VARCHAR(120),
    target_value  NUMERIC(12,2) NOT NULL CHECK (target_value > 0),
    CONSTRAINT uq_mapping UNIQUE (connection_id, metric)
);

-- Raw inbound partner events (system of record for ingestion + audit trail)
CREATE TABLE partner_events (
    id              UUID PRIMARY KEY,
    tenant_id       UUID          NOT NULL,
    user_id         UUID          NOT NULL,
    connection_id   UUID          NOT NULL REFERENCES connections (id) ON DELETE CASCADE,
    provider        VARCHAR(32)   NOT NULL,
    idempotency_key VARCHAR(128)  NOT NULL,
    metric          VARCHAR(32)   NOT NULL,
    metric_value    NUMERIC(12,2) NOT NULL,
    occurred_at     TIMESTAMPTZ   NOT NULL,
    raw_payload     TEXT          NOT NULL,
    status          VARCHAR(16)   NOT NULL,
    reason          VARCHAR(255),
    activity_id     UUID,
    published       BOOLEAN       NOT NULL DEFAULT FALSE,
    received_at     TIMESTAMPTZ   NOT NULL,
    updated_at      TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_partner_event UNIQUE (connection_id, idempotency_key)
);
CREATE INDEX ix_partner_events_user ON partner_events (tenant_id, user_id, received_at DESC);
CREATE INDEX ix_partner_events_unpublished ON partner_events (received_at) WHERE published = FALSE;
