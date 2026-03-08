package com.nova.payment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateRestaurantRequest(
        @NotBlank @Size(min = 1, max = 64) String id,
        @Size(max = 255) String name,
        @NotBlank @Size(max = 64) String timezone
) {}
