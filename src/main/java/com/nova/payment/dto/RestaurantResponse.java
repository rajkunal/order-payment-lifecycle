package com.nova.payment.dto;

import java.time.OffsetDateTime;

public record RestaurantResponse(
        String id,
        String name,
        String timezone,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {}
