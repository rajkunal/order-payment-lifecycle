package com.nova.payment.idempotency;

/**
 * Immutable record stored in both Redis cache and returned from DB lookups.
 * Shared as a DTO within the idempotency package — not a cross-module abstraction.
 */
public record CachedIdempotencyResponse(
        String requestHash,
        String responseBody,
        int statusCode
) {}
