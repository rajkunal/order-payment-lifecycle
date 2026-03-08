package com.nova.payment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

public record ReconciliationRequest(
        @NotBlank String restaurantId,
        @NotNull LocalDate date
) {}
