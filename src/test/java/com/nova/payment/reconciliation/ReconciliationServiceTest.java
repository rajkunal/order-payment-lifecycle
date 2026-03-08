package com.nova.payment.reconciliation;

import com.nova.payment.domain.OrderStatus;
import com.nova.payment.domain.PaymentStatus;
import com.nova.payment.dto.ReconciliationReport;
import com.nova.payment.entity.OrderEntity;
import com.nova.payment.entity.PaymentEntity;
import com.nova.payment.entity.RestaurantEntity;
import com.nova.payment.repository.OrderRepository;
import com.nova.payment.repository.RestaurantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReconciliationServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private RestaurantRepository restaurantRepository;

    private ReconciliationService service;

    @BeforeEach
    void setUp() {
        service = new ReconciliationService(orderRepository, restaurantRepository);
    }

    @Test
    void shouldReturnZeroTotalsWhenNoOrdersExist() {
        when(restaurantRepository.findById("restaurant-1")).thenReturn(Optional.of(restaurant("restaurant-1", "UTC")));
        when(orderRepository.findByRestaurantAndDateRange(eq("restaurant-1"), any(), any()))
                .thenReturn(List.of());

        ReconciliationReport report = service.generateReport("restaurant-1", LocalDate.of(2024, 1, 15));

        assertThat(report.restaurantId()).isEqualTo("restaurant-1");
        assertThat(report.totalAuthorized()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(report.totalCaptured()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(report.totalRefunded()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(report.netSettlement()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(report.orderCount()).isEqualTo(0);
    }

    @Test
    void shouldDefaultToUTCWhenRestaurantTimezoneUnknown() {
        when(restaurantRepository.findById("new-restaurant")).thenReturn(Optional.empty());
        when(orderRepository.findRestaurantTimezone("new-restaurant")).thenReturn(Optional.empty());
        when(orderRepository.findByRestaurantAndDateRange(eq("new-restaurant"), any(), any()))
                .thenReturn(List.of());

        ReconciliationReport report = service.generateReport("new-restaurant", LocalDate.of(2024, 6, 1));

        assertThat(report.timezone()).isEqualTo("UTC");
    }

    @Test
    void shouldSumAuthorizedOrdersOnly() {
        OrderEntity authorizedOrder = buildOrderWithPayment(
                OrderStatus.AUTHORIZED, new BigDecimal("50.00"), BigDecimal.ZERO, BigDecimal.ZERO);

        when(orderRepository.findByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of(authorizedOrder));

        ReconciliationReport report = service.generateReport("r1", LocalDate.now(), ZoneId.of("UTC"));

        assertThat(report.totalAuthorized()).isEqualByComparingTo("50.00");
        assertThat(report.totalCaptured()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(report.totalRefunded()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(report.netSettlement()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void shouldSumCapturedOrdersInAuthorizedAndCapturedTotals() {
        OrderEntity capturedOrder = buildOrderWithPayment(
                OrderStatus.CAPTURED, new BigDecimal("100.00"), new BigDecimal("100.00"), BigDecimal.ZERO);

        when(orderRepository.findByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of(capturedOrder));

        ReconciliationReport report = service.generateReport("r1", LocalDate.now(), ZoneId.of("UTC"));

        assertThat(report.totalAuthorized()).isEqualByComparingTo("100.00");
        assertThat(report.totalCaptured()).isEqualByComparingTo("100.00");
        assertThat(report.netSettlement()).isEqualByComparingTo("100.00");
    }

    @Test
    void shouldComputeNetSettlementCorrectly() {
        OrderEntity partiallyRefunded = buildOrderWithPayment(
                OrderStatus.PARTIALLY_REFUNDED,
                new BigDecimal("100.00"), new BigDecimal("100.00"), new BigDecimal("30.00"));

        when(orderRepository.findByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of(partiallyRefunded));

        ReconciliationReport report = service.generateReport("r1", LocalDate.now(), ZoneId.of("UTC"));

        assertThat(report.totalCaptured()).isEqualByComparingTo("100.00");
        assertThat(report.totalRefunded()).isEqualByComparingTo("30.00");
        assertThat(report.netSettlement()).isEqualByComparingTo("70.00");
    }

    @Test
    void shouldIncludeRefundedOrderInAllTotals() {
        OrderEntity refundedOrder = buildOrderWithPayment(
                OrderStatus.REFUNDED,
                new BigDecimal("75.00"), new BigDecimal("75.00"), new BigDecimal("75.00"));

        when(orderRepository.findByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of(refundedOrder));

        ReconciliationReport report = service.generateReport("r1", LocalDate.now(), ZoneId.of("UTC"));

        assertThat(report.totalAuthorized()).isEqualByComparingTo("75.00");
        assertThat(report.totalCaptured()).isEqualByComparingTo("75.00");
        assertThat(report.totalRefunded()).isEqualByComparingTo("75.00");
        assertThat(report.netSettlement()).isEqualByComparingTo("0.00");
    }

    @Test
    void shouldSkipOrdersWithNoPayment() {
        OrderEntity createdOrder = buildOrderWithPayment(
                OrderStatus.CREATED, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        createdOrder.setPayment(null);

        when(orderRepository.findByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of(createdOrder));

        ReconciliationReport report = service.generateReport("r1", LocalDate.now(), ZoneId.of("UTC"));

        assertThat(report.totalAuthorized()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(report.orderCount()).isEqualTo(1);
    }

    @Test
    void shouldAggregateMultipleOrders() {
        OrderEntity order1 = buildOrderWithPayment(
                OrderStatus.CAPTURED, new BigDecimal("100.00"), new BigDecimal("100.00"), BigDecimal.ZERO);
        OrderEntity order2 = buildOrderWithPayment(
                OrderStatus.PARTIALLY_REFUNDED, new BigDecimal("50.00"), new BigDecimal("50.00"), new BigDecimal("20.00"));

        when(orderRepository.findByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of(order1, order2));

        ReconciliationReport report = service.generateReport("r1", LocalDate.now(), ZoneId.of("UTC"));

        assertThat(report.totalAuthorized()).isEqualByComparingTo("150.00");
        assertThat(report.totalCaptured()).isEqualByComparingTo("150.00");
        assertThat(report.totalRefunded()).isEqualByComparingTo("20.00");
        assertThat(report.netSettlement()).isEqualByComparingTo("130.00");
        assertThat(report.orderCount()).isEqualTo(2);
    }

    @Test
    void shouldUseRestaurantTimezoneFromMasterTable() {
        when(restaurantRepository.findById("r1")).thenReturn(Optional.of(restaurant("r1", "Asia/Tokyo")));
        when(orderRepository.findByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of());

        ReconciliationReport report = service.generateReport("r1", LocalDate.of(2024, 3, 15));

        assertThat(report.timezone()).isEqualTo("Asia/Tokyo");
    }

    @Test
    void shouldFallbackToOrderTimezoneWhenRestaurantNotInMaster() {
        when(restaurantRepository.findById("legacy-restaurant")).thenReturn(Optional.empty());
        when(orderRepository.findRestaurantTimezone("legacy-restaurant")).thenReturn(Optional.of("Europe/London"));
        when(orderRepository.findByRestaurantAndDateRange(eq("legacy-restaurant"), any(), any()))
                .thenReturn(List.of());

        ReconciliationReport report = service.generateReport("legacy-restaurant", LocalDate.of(2024, 6, 1));

        assertThat(report.timezone()).isEqualTo("Europe/London");
    }

    // -- builder --

    private RestaurantEntity restaurant(String id, String timezone) {
        RestaurantEntity r = new RestaurantEntity();
        r.setId(id);
        r.setTimezone(timezone);
        return r;
    }

    private OrderEntity buildOrderWithPayment(
            OrderStatus status, BigDecimal authorized, BigDecimal captured, BigDecimal refunded) {

        PaymentEntity payment = new PaymentEntity();
        payment.setId(UUID.randomUUID());
        payment.setAuthorizedAmount(authorized);
        payment.setCapturedAmount(captured);
        payment.setRefundedAmount(refunded);
        payment.setCurrency("USD");
        payment.setStatus(PaymentStatus.AUTHORIZED);
        payment.setRefunds(List.of());
        payment.setCreatedAt(OffsetDateTime.now());

        OrderEntity order = new OrderEntity();
        order.setId(UUID.randomUUID());
        order.setAmount(authorized);
        order.setCurrency("USD");
        order.setRestaurantId("r1");
        order.setRestaurantTimezone("UTC");
        order.setStatus(status);
        order.setPayment(payment);
        order.setCreatedAt(OffsetDateTime.now());
        order.setUpdatedAt(OffsetDateTime.now());
        return order;
    }
}
