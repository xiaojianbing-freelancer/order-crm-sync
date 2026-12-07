CREATE TABLE orders (
    id             BIGSERIAL PRIMARY KEY,
    external_ref   VARCHAR(64)  NOT NULL UNIQUE,
    customer_name  VARCHAR(255) NOT NULL,
    customer_email VARCHAR(255) NOT NULL,
    amount_minor   BIGINT       NOT NULL CHECK (amount_minor > 0),
    currency       VARCHAR(3)   NOT NULL,
    status         VARCHAR(32)  NOT NULL,
    crm_deal_id    VARCHAR(255),
    crm_synced_at  TIMESTAMPTZ,
    created_at     TIMESTAMPTZ  NOT NULL,
    updated_at     TIMESTAMPTZ,
    version        BIGINT       NOT NULL DEFAULT 0
);

CREATE TABLE outbox_events (
    id              BIGSERIAL PRIMARY KEY,
    aggregate_ref   VARCHAR(64)  NOT NULL,
    event_type      VARCHAR(64)  NOT NULL,
    payload         TEXT         NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    attempts        INT          NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ  NOT NULL,
    last_error      VARCHAR(1000),
    created_at      TIMESTAMPTZ  NOT NULL,
    sent_at         TIMESTAMPTZ
);

-- The relay only ever scans pending, due rows: keep that index small with a partial index.
CREATE INDEX idx_outbox_pending_due ON outbox_events (next_attempt_at, id) WHERE status = 'PENDING';

CREATE TABLE crm_inbound_events (
    event_id    VARCHAR(255) PRIMARY KEY,
    type        VARCHAR(64)  NOT NULL,
    received_at TIMESTAMPTZ  NOT NULL
);
