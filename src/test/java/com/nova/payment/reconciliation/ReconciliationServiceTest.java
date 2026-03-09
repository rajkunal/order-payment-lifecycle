package com.nova.payment.reconciliation;

import com.nova.payment.dto.ReconciliationReport;
import com.nova.payment.entity.OrderEntity;
import com.nova.payment.entity.PaymentEntity;
import com.nova.payment.entity.RefundEntity;
import com.nova.payment.entity.RestaurantEntity;
import com.nova.payment.repository.OrderRepository;
import com.nova.payment.repository.PaymentRepository;
import com.nova.payment.repository.RefundRepository;
import com.nova.payment.repository.RestaurantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.quality.Strictness;
import org.mockito.junit.jupiter.MockitoSettings;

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
@MockitoSettings(strictness = Strictness.LENIENT)
class ReconciliationServiceTest {

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private RefundRepository refundRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private RestaurantRepository restaurantRepository;

    private ReconciliationService service;

    @BeforeEach
    void setUp() {
        service = new ReconciliationService(
                paymentRepository, refundRepository, orderRepository, restaurantRepository);
    }

    @Test
    void shouldReturnZeroTotalsWhenNoActivityOnDay() {
        when(restaurantRepository.findById("restaurant-1")).thenReturn(Optional.of(restaurant("restaurant-1", "UTC")));
        when(paymentRepository.findPaymentsCapturedByRestaurantAndDateRange(eq("restaurant-1"), any(), any()))
                .thenReturn(List.of());
        when(refundRepository.findRefundsByRestaurantAndDateRange(eq("restaurant-1"), any(), any()))
                .thenReturn(List.of());
        when(paymentRepository.findPaymentsAuthorizedByRestaurantAndDateRange(eq("restaurant-1"), any(), any()))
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
        when(paymentRepository.findPaymentsCapturedByRestaurantAndDateRange(eq("new-restaurant"), any(), any()))
                .thenReturn(List.of());
        when(refundRepository.findRefundsByRestaurantAndDateRange(eq("new-restaurant"), any(), any()))
                .thenReturn(List.of());
        when(paymentRepository.findPaymentsAuthorizedByRestaurantAndDateRange(eq("new-restaurant"), any(), any()))
                .thenReturn(List.of());

        ReconciliationReport report = service.generateReport("new-restaurant", LocalDate.of(2024, 6, 1));

        assertThat(report.timezone()).isEqualTo("UTC");
    }

    @Test
    void shouldSumAuthorizationsOnDay() {
        PaymentEntity authPayment = paymentWithOrder("r1", new BigDecimal("50.00"), null, null);
        when(restaurantRepository.findById("r1")).thenReturn(Optional.of(restaurant("r1", "UTC")));
        when(paymentRepository.findPaymentsCapturedByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of());
        when(refundRepository.findRefundsByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of());
        when(paymentRepository.findPaymentsAuthorizedByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of(authPayment));

        ReconciliationReport report = service.generateReport("r1", LocalDate.now(), ZoneId.of("UTC"));

        assertThat(report.totalAuthorized()).isEqualByComparingTo("50.00");
        assertThat(report.totalCaptured()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(report.totalRefunded()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(report.netSettlement()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void shouldSumCapturesOnDay() {
        PaymentEntity capturedPayment = paymentWithOrder("r1", new BigDecimal("100.00"),
                new BigDecimal("100.00"), OffsetDateTime.now());
        when(restaurantRepository.findById("r1")).thenReturn(Optional.of(restaurant("r1", "UTC")));
        when(paymentRepository.findPaymentsCapturedByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of(capturedPayment));
        when(refundRepository.findRefundsByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of());
        when(paymentRepository.findPaymentsAuthorizedByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of(capturedPayment));

        ReconciliationReport report = service.generateReport("r1", LocalDate.now(), ZoneId.of("UTC"));

        assertThat(report.totalAuthorized()).isEqualByComparingTo("100.00");
        assertThat(report.totalCaptured()).isEqualByComparingTo("100.00");
        assertThat(report.netSettlement()).isEqualByComparingTo("100.00");
        assertThat(report.orderCount()).isEqualTo(1);
    }

    @Test
    void shouldSumRefundsOnDay() {
        PaymentEntity payment = paymentWithOrder("r1", new BigDecimal("100.00"),
                new BigDecimal("100.00"), OffsetDateTime.now());
        RefundEntity refund = refundEntity(payment, new BigDecimal("30.00"));
        when(restaurantRepository.findById("r1")).thenReturn(Optional.of(restaurant("r1", "UTC")));
        when(paymentRepository.findPaymentsCapturedByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of());
        when(refundRepository.findRefundsByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of(refund));
        when(paymentRepository.findPaymentsAuthorizedByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of());

        ReconciliationReport report = service.generateReport("r1", LocalDate.now(), ZoneId.of("UTC"));

        assertThat(report.totalCaptured()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(report.totalRefunded()).isEqualByComparingTo("30.00");
        assertThat(report.netSettlement()).isEqualByComparingTo("-30.00");
    }

    @Test
    void shouldComputeNetSettlementCorrectly() {
        PaymentEntity capture1 = paymentWithOrder("r1", new BigDecimal("100.00"),
                new BigDecimal("100.00"), OffsetDateTime.now());
        PaymentEntity capture2 = paymentWithOrder("r1", new BigDecimal("50.00"),
                new BigDecimal("50.00"), OffsetDateTime.now());
        RefundEntity refund = refundEntity(capture1, new BigDecimal("30.00"));
        when(restaurantRepository.findById("r1")).thenReturn(Optional.of(restaurant("r1", "UTC")));
        when(paymentRepository.findPaymentsCapturedByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of(capture1, capture2));
        when(refundRepository.findRefundsByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of(refund));
        when(paymentRepository.findPaymentsAuthorizedByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of(capture1, capture2));

        ReconciliationReport report = service.generateReport("r1", LocalDate.now(), ZoneId.of("UTC"));

        assertThat(report.totalCaptured()).isEqualByComparingTo("150.00");
        assertThat(report.totalRefunded()).isEqualByComparingTo("30.00");
        assertThat(report.netSettlement()).isEqualByComparingTo("120.00");
        assertThat(report.orderCount()).isEqualTo(2);
    }

    @Test
    void shouldIncludeRefundsOnDayRegardlessOfOrderDate() {
        // Refund happened today for an order captured earlier - event-based: refund appears in today's report
        PaymentEntity payment = paymentWithOrder("r1", new BigDecimal("75.00"),
                new BigDecimal("75.00"), OffsetDateTime.now().minusDays(3)); // captured 3 days ago
        RefundEntity refund = refundEntity(payment, new BigDecimal("75.00"));
        when(restaurantRepository.findById("r1")).thenReturn(Optional.of(restaurant("r1", "UTC")));
        when(paymentRepository.findPaymentsCapturedByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of());
        when(refundRepository.findRefundsByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of(refund));
        when(paymentRepository.findPaymentsAuthorizedByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of());

        ReconciliationReport report = service.generateReport("r1", LocalDate.now(), ZoneId.of("UTC"));

        // No captures today, but refund happened today - appears in today's report
        assertThat(report.totalCaptured()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(report.totalRefunded()).isEqualByComparingTo("75.00");
        assertThat(report.netSettlement()).isEqualByComparingTo("-75.00");
    }

    @Test
    void shouldUseRestaurantTimezoneFromMasterTable() {
        when(restaurantRepository.findById("r1")).thenReturn(Optional.of(restaurant("r1", "Asia/Tokyo")));
        when(paymentRepository.findPaymentsCapturedByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of());
        when(refundRepository.findRefundsByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of());
        when(paymentRepository.findPaymentsAuthorizedByRestaurantAndDateRange(eq("r1"), any(), any()))
                .thenReturn(List.of());

        ReconciliationReport report = service.generateReport("r1", LocalDate.of(2024, 3, 15));

        assertThat(report.timezone()).isEqualTo("Asia/Tokyo");
    }

    @Test
    void shouldFallbackToOrderTimezoneWhenRestaurantNotInMaster() {
        when(restaurantRepository.findById("legacy-restaurant")).thenReturn(Optional.empty());
        when(orderRepository.findRestaurantTimezone("legacy-restaurant")).thenReturn(Optional.of("Europe/London"));
        when(paymentRepository.findPaymentsCapturedByRestaurantAndDateRange(eq("legacy-restaurant"), any(), any()))
                .thenReturn(List.of());
        when(refundRepository.findRefundsByRestaurantAndDateRange(eq("legacy-restaurant"), any(), any()))
                .thenReturn(List.of());
        when(paymentRepository.findPaymentsAuthorizedByRestaurantAndDateRange(eq("legacy-restaurant"), any(), any()))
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

    private PaymentEntity paymentWithOrder(String restaurantId, BigDecimal authorized, BigDecimal captured,
                                           OffsetDateTime capturedAt) {
        OrderEntity order = new OrderEntity();
        order.setId(UUID.randomUUID());
        order.setRestaurantId(restaurantId);
        order.setRestaurantTimezone("UTC");
        PaymentEntity payment = new PaymentEntity();
        payment.setId(UUID.randomUUID());
        payment.setOrder(order);
        payment.setAuthorizedAmount(authorized);
        payment.setCapturedAmount(captured != null ? captured : BigDecimal.ZERO);
        payment.setRefundedAmount(BigDecimal.ZERO);
        payment.setCurrency("USD");
        payment.setCapturedAt(capturedAt);
        payment.setCreatedAt(OffsetDateTime.now());
        return payment;
    }

    private RefundEntity refundEntity(PaymentEntity payment, BigDecimal amount) {
        RefundEntity r = new RefundEntity();
        r.setId(UUID.randomUUID());
        r.setPayment(payment);
        r.setAmount(amount);
        r.setCreatedAt(OffsetDateTime.now());
        return r;
    }
}
