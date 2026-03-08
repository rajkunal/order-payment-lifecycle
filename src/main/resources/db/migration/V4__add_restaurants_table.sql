-- =============================================================================
-- V4: Restaurant Master Table
-- =============================================================================
-- Design: Single source of truth for restaurant timezone.
-- Order creation requires restaurant to exist; timezone is looked up from here.
-- Reconciliation uses this table for timezone; falls back to orders if not found
-- (backward compatibility for existing data).
-- =============================================================================

CREATE TABLE restaurants (
    id              VARCHAR(64)     PRIMARY KEY,
    name            VARCHAR(255),
    timezone        VARCHAR(64)     NOT NULL,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ     NOT NULL DEFAULT now()
);

CREATE INDEX idx_restaurants_timezone ON restaurants(timezone);
