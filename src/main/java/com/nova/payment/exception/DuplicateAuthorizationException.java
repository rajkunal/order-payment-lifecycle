package com.nova.payment.exception;

import java.util.UUID;

public class DuplicateAuthorizationException extends RuntimeException {
    public DuplicateAuthorizationException(UUID orderId) {
        super("Authorization already exists for order: " + orderId);
    }
}
