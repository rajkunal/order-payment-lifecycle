package com.nova.payment.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ReconciliationReport(
        String restaurantId,
        LocalDate date,
        String timezone,
        BigDecimal totalAuthorized,
        BigDecimal totalCaptured,
        BigDecimal totalRefunded,
        BigDecimal netSettlement,
        int orderCount
) {}
