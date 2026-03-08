package com.nova.payment.dto;

import jakarta.validation.constraints.Size;

public record UpdateRestaurantRequest(
        @Size(max = 255) String name,
        @Size(max = 64) String timezone
) {}
