package com.nova.payment.reconciliation;

import com.nova.payment.domain.OrderStatus;
import com.nova.payment.dto.ReconciliationReport;
import com.nova.payment.entity.OrderEntity;
import com.nova.payment.entity.PaymentEntity;
import com.nova.payment.repository.OrderRepository;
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
 * Timezone handling:
 * - Restaurant master table is the source of truth for timezone.
 * - Falls back to latest order's timezone if restaurant not in master (backward compatibility).
 * - We convert the local date boundaries (start of day, end of day) to
 *   OffsetDateTime for the database query.
 * - This means a "day" for a restaurant in America/New_York is
 *   00:00-23:59:59 ET, not UTC.
 *
 * Edge case: DST transitions
 * - On spring-forward days, there are only 23 hours.
 * - On fall-back days, there are 25 hours.
 * - ZonedDateTime.toOffsetDateTime() handles this correctly because it
 *   resolves the zone rules for the specific date.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReconciliationService {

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

        List<OrderEntity> orders = orderRepository.findByRestaurantAndDateRange(
                restaurantId, startUtc, endUtc);

        BigDecimal totalAuthorized = BigDecimal.ZERO;
        BigDecimal totalCaptured = BigDecimal.ZERO;
        BigDecimal totalRefunded = BigDecimal.ZERO;

        for (OrderEntity order : orders) {
            PaymentEntity payment = order.getPayment();
            if (payment == null) continue;

            if (order.getStatus() != OrderStatus.CREATED) {
                totalAuthorized = totalAuthorized.add(payment.getAuthorizedAmount());
            }

            if (order.getStatus() == OrderStatus.CAPTURED
                    || order.getStatus() == OrderStatus.PARTIALLY_REFUNDED
                    || order.getStatus() == OrderStatus.REFUNDED) {
                totalCaptured = totalCaptured.add(payment.getCapturedAmount());
            }

            totalRefunded = totalRefunded.add(payment.getRefundedAmount());
        }

        BigDecimal netSettlement = totalCaptured.subtract(totalRefunded);

        return new ReconciliationReport(
                restaurantId,
                date,
                zoneId.getId(),
                totalAuthorized,
                totalCaptured,
                totalRefunded,
                netSettlement,
                orders.size()
        );
    }
}
