-- =============================================================================
-- V1: Initial Schema for Nova Payment Service
-- =============================================================================
-- Design decisions:
-- 1. orders table: Core entity, uses UUID PK for distributed-friendliness.
--    restaurant_timezone stored per-order to support correct reconciliation.
-- 2. payments table: One-to-one with orders. Separate table keeps payment
--    concerns (auth, capture) decoupled from order metadata. version column
--    enables optimistic locking to prevent double-capture races.
-- 3. refunds table: One-to-many with payments. Each partial/full refund is
--    a separate record for auditability.
-- 4. idempotency_keys: Stripe-style idempotency. request_hash detects
--    mismatched replays. Indexed on key for O(1) lookup.
-- 5. outbox_events: Transactional outbox for Kafka. Events written in the
--    same DB transaction as state changes, then polled and published.
--    processed flag + index enables efficient polling.
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

-- -------------------------------------------------------------------
-- ORDERS
-- -------------------------------------------------------------------
CREATE TABLE orders (
    id                UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    amount            NUMERIC(19,4)   NOT NULL CHECK (amount > 0),
    currency          VARCHAR(3)      NOT NULL,
    restaurant_id     VARCHAR(64)     NOT NULL,
    restaurant_timezone VARCHAR(64)   NOT NULL,
    status            VARCHAR(32)     NOT NULL DEFAULT 'CREATED',
    created_at        TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT chk_order_status CHECK (
        status IN ('CREATED','AUTHORIZED','CAPTURED','PARTIALLY_REFUNDED','REFUNDED')
    )
);

CREATE INDEX idx_orders_restaurant_id ON orders(restaurant_id);
CREATE INDEX idx_orders_status ON orders(status);
CREATE INDEX idx_orders_created_at ON orders(created_at);
-- Composite index for reconciliation queries: restaurant + time range
CREATE INDEX idx_orders_restaurant_created ON orders(restaurant_id, created_at);

-- -------------------------------------------------------------------
-- PAYMENTS
-- -------------------------------------------------------------------
CREATE TABLE payments (
    id                  UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    order_id            UUID            NOT NULL UNIQUE REFERENCES orders(id),
    authorized_amount   NUMERIC(19,4)   NOT NULL CHECK (authorized_amount > 0),
    captured_amount     NUMERIC(19,4)   DEFAULT 0 CHECK (captured_amount >= 0),
    refunded_amount     NUMERIC(19,4)   DEFAULT 0 CHECK (refunded_amount >= 0),
    currency            VARCHAR(3)      NOT NULL,
    status              VARCHAR(32)     NOT NULL DEFAULT 'AUTHORIZED',
    authorization_code  VARCHAR(64),
    captured_at         TIMESTAMPTZ,
    version             BIGINT          NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT chk_payment_status CHECK (
        status IN ('AUTHORIZED','CAPTURED','PARTIALLY_REFUNDED','REFUNDED')
    ),
    CONSTRAINT chk_refunded_le_captured CHECK (refunded_amount <= captured_amount)
);

CREATE INDEX idx_payments_order_id ON payments(order_id);
CREATE INDEX idx_payments_status ON payments(status);

-- -------------------------------------------------------------------
-- REFUNDS
-- -------------------------------------------------------------------
CREATE TABLE refunds (
    id              UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    payment_id      UUID            NOT NULL REFERENCES payments(id),
    amount          NUMERIC(19,4)   NOT NULL CHECK (amount > 0),
    reason          VARCHAR(512),
    status          VARCHAR(32)     NOT NULL DEFAULT 'COMPLETED',
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT chk_refund_status CHECK (status IN ('COMPLETED','FAILED'))
);

CREATE INDEX idx_refunds_payment_id ON refunds(payment_id);

-- -------------------------------------------------------------------
-- IDEMPOTENCY KEYS
-- -------------------------------------------------------------------
CREATE TABLE idempotency_keys (
    id              UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    idempotency_key VARCHAR(256)    NOT NULL UNIQUE,
    request_hash    VARCHAR(64)     NOT NULL,
    request_path    VARCHAR(256)    NOT NULL,
    response_body   TEXT,
    response_status INTEGER,
    status          VARCHAR(32)     NOT NULL DEFAULT 'PROCESSING',
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    expires_at      TIMESTAMPTZ     NOT NULL DEFAULT (now() + INTERVAL '24 hours'),

    CONSTRAINT chk_idemp_status CHECK (status IN ('PROCESSING','COMPLETED','FAILED'))
);

CREATE INDEX idx_idempotency_key ON idempotency_keys(idempotency_key);
CREATE INDEX idx_idempotency_expires ON idempotency_keys(expires_at);

-- -------------------------------------------------------------------
-- OUTBOX EVENTS
-- -------------------------------------------------------------------
CREATE TABLE outbox_events (
    id              UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    aggregate_type  VARCHAR(64)     NOT NULL,
    aggregate_id    UUID            NOT NULL,
    event_type      VARCHAR(128)    NOT NULL,
    payload         TEXT            NOT NULL,
    processed       BOOLEAN         NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    processed_at    TIMESTAMPTZ
);

-- Partial index: only unprocessed events, enabling efficient polling
CREATE INDEX idx_outbox_unprocessed ON outbox_events(created_at) WHERE processed = FALSE;
CREATE INDEX idx_outbox_aggregate ON outbox_events(aggregate_type, aggregate_id);
