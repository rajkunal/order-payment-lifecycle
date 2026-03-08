package com.nova.payment.exception;

import java.math.BigDecimal;

public class RefundExceedsCaptureException extends RuntimeException {
    public RefundExceedsCaptureException(BigDecimal requested, BigDecimal available) {
        super("Refund amount %s exceeds available amount %s".formatted(requested, available));
    }
}
