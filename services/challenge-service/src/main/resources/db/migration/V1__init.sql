CREATE TABLE challenges (
    id               UUID PRIMARY KEY,
    tenant_id        UUID         NOT NULL,
    owner_id         UUID         NOT NULL,
    name             VARCHAR(120) NOT NULL,
    description      VARCHAR(1000),
    category         VARCHAR(60),
    visibility       VARCHAR(10)  NOT NULL,
    start_date       DATE         NOT NULL,
    end_date         DATE         NOT NULL,
    target_per_week  INT          NOT NULL DEFAULT 3,
    created_at       TIMESTAMPTZ  NOT NULL,
    CONSTRAINT chk_dates CHECK (end_date >= start_date)
);
CREATE INDEX idx_challenges_tenant ON challenges (tenant_id, visibility);

CREATE TABLE participants (
    challenge_id  UUID        NOT NULL REFERENCES challenges (id) ON DELETE CASCADE,
    user_id       UUID        NOT NULL,
    tenant_id     UUID        NOT NULL,
    display_name  VARCHAR(120),
    role          VARCHAR(10) NOT NULL,
    joined_at     TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (challenge_id, user_id)
);
CREATE INDEX idx_participants_user ON participants (tenant_id, user_id);

CREATE TABLE invites (
    id            UUID PRIMARY KEY,
    challenge_id  UUID         NOT NULL REFERENCES challenges (id) ON DELETE CASCADE,
    tenant_id     UUID         NOT NULL,
    email         VARCHAR(255) NOT NULL,
    invited_by    UUID         NOT NULL,
    status        VARCHAR(10)  NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_invite UNIQUE (challenge_id, email)
);
CREATE INDEX idx_invites_email ON invites (tenant_id, email, status);

CREATE TABLE feed_items (
    id            UUID PRIMARY KEY,
    challenge_id  UUID         NOT NULL REFERENCES challenges (id) ON DELETE CASCADE,
    tenant_id     UUID         NOT NULL,
    user_id       UUID,
    display_name  VARCHAR(120),
    type          VARCHAR(20)  NOT NULL,
    message       VARCHAR(500) NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_feed_challenge ON feed_items (challenge_id, created_at DESC);

CREATE TABLE processed_events (
    event_id      VARCHAR(100) PRIMARY KEY,
    processed_at  TIMESTAMPTZ NOT NULL
);
