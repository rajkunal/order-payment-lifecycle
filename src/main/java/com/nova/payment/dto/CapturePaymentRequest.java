package com.nova.payment.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record CapturePaymentRequest(
        @NotNull UUID orderId
) {}
