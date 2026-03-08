package com.nova.payment.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record RefundResponse(
        UUID refundId,
        BigDecimal amount,
        String reason,
        String status,
        OffsetDateTime createdAt
) {}
