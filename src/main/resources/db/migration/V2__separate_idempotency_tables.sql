-- =============================================================================
-- V2: Separate idempotency tables per bounded context
-- =============================================================================
-- The original shared idempotency_keys table couples order and payment
-- concerns. Splitting into domain-specific tables means each bounded
-- context owns its data fully — a prerequisite for microservice extraction.
-- =============================================================================

CREATE TABLE order_idempotency_keys (
    id              UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    idempotency_key VARCHAR(256)    NOT NULL UNIQUE,
    request_hash    VARCHAR(64)     NOT NULL,
    response_body   TEXT,
    response_status INTEGER,
    status          VARCHAR(32)     NOT NULL DEFAULT 'PROCESSING',
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    expires_at      TIMESTAMPTZ     NOT NULL DEFAULT (now() + INTERVAL '24 hours'),

    CONSTRAINT chk_order_idemp_status CHECK (status IN ('PROCESSING','COMPLETED','FAILED'))
);

CREATE INDEX idx_order_idemp_key ON order_idempotency_keys(idempotency_key);
CREATE INDEX idx_order_idemp_expires ON order_idempotency_keys(expires_at);

CREATE TABLE payment_idempotency_keys (
    id              UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    idempotency_key VARCHAR(256)    NOT NULL UNIQUE,
    request_hash    VARCHAR(64)     NOT NULL,
    operation       VARCHAR(32)     NOT NULL,
    response_body   TEXT,
    response_status INTEGER,
    status          VARCHAR(32)     NOT NULL DEFAULT 'PROCESSING',
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    expires_at      TIMESTAMPTZ     NOT NULL DEFAULT (now() + INTERVAL '24 hours'),

    CONSTRAINT chk_payment_idemp_status CHECK (status IN ('PROCESSING','COMPLETED','FAILED')),
    CONSTRAINT chk_payment_idemp_op CHECK (operation IN ('AUTHORIZE','CAPTURE','REFUND'))
);

CREATE INDEX idx_payment_idemp_key ON payment_idempotency_keys(idempotency_key);
CREATE INDEX idx_payment_idemp_expires ON payment_idempotency_keys(expires_at);
