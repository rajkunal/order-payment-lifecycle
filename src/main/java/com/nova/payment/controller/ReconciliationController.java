package com.nova.payment.controller;

import com.nova.payment.dto.ApiResponse;
import com.nova.payment.dto.ReconciliationReport;
import com.nova.payment.reconciliation.ReconciliationService;
import com.nova.payment.util.CorrelationIdHolder;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@Slf4j
@RestController
@RequestMapping("/reconciliation")
@RequiredArgsConstructor
@Tag(name = "Reconciliation", description = "Daily reconciliation reports")
public class ReconciliationController {

    private final ReconciliationService reconciliationService;

    @GetMapping("/daily")
    @Operation(summary = "Generate daily reconciliation report for a restaurant")
    public ResponseEntity<ApiResponse<ReconciliationReport>> getDailyReport(
            @RequestParam String restaurantId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {

        log.info("GET /reconciliation/daily restaurantId={} date={}", restaurantId, date);
        ReconciliationReport report = reconciliationService.generateReport(restaurantId, date);
        log.info("GET /reconciliation/daily completed restaurantId={} orders={} netSettlement={}",
                restaurantId, report.orderCount(), report.netSettlement());
        return ResponseEntity.ok(ApiResponse.ok(report, CorrelationIdHolder.get()));
    }
}
