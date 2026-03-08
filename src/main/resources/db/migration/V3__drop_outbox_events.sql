-- V3: Remove outbox_events table
-- Kafka integration has been removed. The outbox_events table is no longer needed.
DROP TABLE IF EXISTS outbox_events;
