package com.nova.payment.exception;

public class IdempotencyConflictException extends RuntimeException {
    public IdempotencyConflictException(String key) {
        super("Idempotency key '%s' already used with different request body".formatted(key));
    }
}
