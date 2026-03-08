package com.nova.payment.mapper;

import com.nova.payment.domain.OrderStatus;
import com.nova.payment.domain.PaymentStatus;
import com.nova.payment.dto.OrderResponse;
import com.nova.payment.dto.PaymentResponse;
import com.nova.payment.dto.RefundResponse;
import com.nova.payment.entity.OrderEntity;
import com.nova.payment.entity.PaymentEntity;
import com.nova.payment.entity.RefundEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class OrderMapperTest {

    private OrderMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = new OrderMapper();
    }

    @Test
    void shouldMapOrderEntityToResponseWithNoPayment() {
        OrderEntity order = buildOrder(null);

        OrderResponse response = mapper.toOrderResponse(order);

        assertThat(response.orderId()).isEqualTo(order.getId());
        assertThat(response.amount()).isEqualByComparingTo("99.99");
        assertThat(response.currency()).isEqualTo("USD");
        assertThat(response.restaurantId()).isEqualTo("restaurant-1");
        assertThat(response.status()).isEqualTo("CREATED");
        assertThat(response.payment()).isNull();
    }

    @Test
    void shouldMapOrderEntityToResponseWithPayment() {
        PaymentEntity payment = buildPayment();
        OrderEntity order = buildOrder(payment);

        OrderResponse response = mapper.toOrderResponse(order);

        assertThat(response.payment()).isNotNull();
        assertThat(response.payment().status()).isEqualTo("AUTHORIZED");
        assertThat(response.payment().authorizedAmount()).isEqualByComparingTo("99.99");
    }

    @Test
    void shouldMapPaymentEntityWithNoRefunds() {
        PaymentEntity payment = buildPayment();
        payment.setRefunds(null);

        PaymentResponse response = mapper.toPaymentResponse(payment);

        assertThat(response.paymentId()).isEqualTo(payment.getId());
        assertThat(response.authorizedAmount()).isEqualByComparingTo("99.99");
        assertThat(response.capturedAmount()).isEqualByComparingTo("0.00");
        assertThat(response.refundedAmount()).isEqualByComparingTo("0.00");
        assertThat(response.currency()).isEqualTo("USD");
        assertThat(response.status()).isEqualTo("AUTHORIZED");
        assertThat(response.authorizationCode()).isEqualTo("AUTH-TEST");
        assertThat(response.refunds()).isEmpty();
    }

    @Test
    void shouldMapPaymentEntityWithRefunds() {
        RefundEntity refund = buildRefund();
        PaymentEntity payment = buildPayment();
        payment.setRefunds(List.of(refund));

        PaymentResponse response = mapper.toPaymentResponse(payment);

        assertThat(response.refunds()).hasSize(1);
        assertThat(response.refunds().get(0).amount()).isEqualByComparingTo("25.00");
        assertThat(response.refunds().get(0).reason()).isEqualTo("Customer request");
        assertThat(response.refunds().get(0).status()).isEqualTo("COMPLETED");
    }

    @Test
    void shouldMapRefundEntityToResponse() {
        RefundEntity refund = buildRefund();

        RefundResponse response = mapper.toRefundResponse(refund);

        assertThat(response.refundId()).isEqualTo(refund.getId());
        assertThat(response.amount()).isEqualByComparingTo("25.00");
        assertThat(response.reason()).isEqualTo("Customer request");
        assertThat(response.status()).isEqualTo("COMPLETED");
        assertThat(response.createdAt()).isNotNull();
    }

    @Test
    void shouldHandleNullRefundReason() {
        RefundEntity refund = buildRefund();
        refund.setReason(null);

        RefundResponse response = mapper.toRefundResponse(refund);

        assertThat(response.reason()).isNull();
    }

    // -- builders --

    private OrderEntity buildOrder(PaymentEntity payment) {
        OrderEntity order = new OrderEntity();
        order.setId(UUID.randomUUID());
        order.setAmount(new BigDecimal("99.99"));
        order.setCurrency("USD");
        order.setRestaurantId("restaurant-1");
        order.setRestaurantTimezone("America/New_York");
        order.setStatus(OrderStatus.CREATED);
        order.setPayment(payment);
        order.setCreatedAt(OffsetDateTime.now());
        order.setUpdatedAt(OffsetDateTime.now());
        return order;
    }

    private PaymentEntity buildPayment() {
        PaymentEntity payment = new PaymentEntity();
        payment.setId(UUID.randomUUID());
        payment.setAuthorizedAmount(new BigDecimal("99.99"));
        payment.setCapturedAmount(new BigDecimal("0.00"));
        payment.setRefundedAmount(new BigDecimal("0.00"));
        payment.setCurrency("USD");
        payment.setStatus(PaymentStatus.AUTHORIZED);
        payment.setAuthorizationCode("AUTH-TEST");
        payment.setRefunds(List.of());
        payment.setCreatedAt(OffsetDateTime.now());
        return payment;
    }

    private RefundEntity buildRefund() {
        RefundEntity refund = new RefundEntity();
        refund.setId(UUID.randomUUID());
        refund.setAmount(new BigDecimal("25.00"));
        refund.setReason("Customer request");
        refund.setStatus("COMPLETED");
        refund.setCreatedAt(OffsetDateTime.now());
        return refund;
    }
}
