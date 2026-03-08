package com.nova.payment.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record PaymentResponse(
        UUID paymentId,
        BigDecimal authorizedAmount,
        BigDecimal capturedAmount,
        BigDecimal refundedAmount,
        String currency,
        String status,
        String authorizationCode,
        OffsetDateTime capturedAt,
        List<RefundResponse> refunds,
        OffsetDateTime createdAt
) {}
