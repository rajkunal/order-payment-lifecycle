package com.nova.payment.reconciliation;

import com.nova.payment.dto.ReconciliationReport;
import com.nova.payment.entity.PaymentEntity;
import com.nova.payment.entity.RefundEntity;
import com.nova.payment.repository.OrderRepository;
import com.nova.payment.repository.PaymentRepository;
import com.nova.payment.repository.RefundRepository;
import com.nova.payment.repository.RestaurantRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.*;
import java.util.List;

/**
 * Reconciliation engine that computes daily settlement reports.
 *
 * Event-based logic: Day N report = settlement activity that occurred on Day N
 * (in the restaurant's timezone), not when orders were created.
 *
 * - totalCaptured: payments where capturedAt falls on Day N
 * - totalRefunded: refunds where createdAt falls on Day N
 * - totalAuthorized: payments where createdAt (authorization) falls on Day N
 *
 * This ensures a refund on Day 4 appears in the Day 4 report, not the order's creation day.
 *
 * Timezone handling:
 * - Restaurant master table is the source of truth for timezone.
 * - Falls back to latest order's timezone if restaurant not in master (backward compatibility).
 * - DST transitions are handled correctly by ZonedDateTime.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReconciliationService {

    private final PaymentRepository paymentRepository;
    private final RefundRepository refundRepository;
    private final OrderRepository orderRepository;
    private final RestaurantRepository restaurantRepository;

    @Transactional(readOnly = true)
    public ReconciliationReport generateReport(String restaurantId, LocalDate date) {
        String timezone = restaurantRepository.findById(restaurantId)
                .map(r -> r.getTimezone())
                .or(() -> orderRepository.findRestaurantTimezone(restaurantId))
                .orElse("UTC");
        return generateReport(restaurantId, date, ZoneId.of(timezone));
    }

    @Transactional(readOnly = true)
    public ReconciliationReport generateReport(String restaurantId, LocalDate date, ZoneId zoneId) {
        ZonedDateTime startOfDay = date.atStartOfDay(zoneId);
        ZonedDateTime endOfDay = date.plusDays(1).atStartOfDay(zoneId);

        OffsetDateTime startUtc = startOfDay.toOffsetDateTime();
        OffsetDateTime endUtc = endOfDay.toOffsetDateTime();

        log.info("Reconciliation for restaurant={} date={} tz={} range=[{}, {})",
                restaurantId, date, zoneId, startUtc, endUtc);

        // Event-based: captures that happened on this day
        List<PaymentEntity> capturesOnDay = paymentRepository.findPaymentsCapturedByRestaurantAndDateRange(
                restaurantId, startUtc, endUtc);

        // Event-based: refunds that happened on this day
        List<RefundEntity> refundsOnDay = refundRepository.findRefundsByRestaurantAndDateRange(
                restaurantId, startUtc, endUtc);

        // Event-based: authorizations that happened on this day
        List<PaymentEntity> authorizationsOnDay = paymentRepository.findPaymentsAuthorizedByRestaurantAndDateRange(
                restaurantId, startUtc, endUtc);

        BigDecimal totalAuthorized = authorizationsOnDay.stream()
                .map(PaymentEntity::getAuthorizedAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal totalCaptured = capturesOnDay.stream()
                .map(p -> p.getCapturedAmount() != null ? p.getCapturedAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal totalRefunded = refundsOnDay.stream()
                .map(RefundEntity::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal netSettlement = totalCaptured.subtract(totalRefunded);

        int captureCount = capturesOnDay.size();

        return new ReconciliationReport(
                restaurantId,
                date,
                zoneId.getId(),
                totalAuthorized,
                totalCaptured,
                totalRefunded,
                netSettlement,
                captureCount
        );
    }
}
