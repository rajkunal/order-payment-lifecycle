package com.nova.payment.exception;

public class IllegalPaymentStateException extends RuntimeException {
    public IllegalPaymentStateException(String message) {
        super(message);
    }
}
