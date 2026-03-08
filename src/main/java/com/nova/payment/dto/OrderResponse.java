package com.nova.payment.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record OrderResponse(
        UUID orderId,
        BigDecimal amount,
        String currency,
        String restaurantId,
        String status,
        PaymentResponse payment,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {}
