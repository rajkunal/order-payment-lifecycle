package com.nova.payment.mapper;

import com.nova.payment.dto.*;
import com.nova.payment.entity.OrderEntity;
import com.nova.payment.entity.PaymentEntity;
import com.nova.payment.entity.RefundEntity;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;

@Component
public class OrderMapper {

    public OrderResponse toOrderResponse(OrderEntity order) {
        PaymentResponse paymentResponse = null;
        if (order.getPayment() != null) {
            paymentResponse = toPaymentResponse(order.getPayment());
        }
        return new OrderResponse(
                order.getId(),
                order.getAmount(),
                order.getCurrency(),
                order.getRestaurantId(),
                order.getStatus().name(),
                paymentResponse,
                order.getCreatedAt(),
                order.getUpdatedAt()
        );
    }

    public PaymentResponse toPaymentResponse(PaymentEntity payment) {
        List<RefundResponse> refundResponses = payment.getRefunds() != null
                ? payment.getRefunds().stream().map(this::toRefundResponse).toList()
                : Collections.emptyList();

        return new PaymentResponse(
                payment.getId(),
                payment.getAuthorizedAmount(),
                payment.getCapturedAmount(),
                payment.getRefundedAmount(),
                payment.getCurrency(),
                payment.getStatus().name(),
                payment.getAuthorizationCode(),
                payment.getCapturedAt(),
                refundResponses,
                payment.getCreatedAt()
        );
    }

    public RefundResponse toRefundResponse(RefundEntity refund) {
        return new RefundResponse(
                refund.getId(),
                refund.getAmount(),
                refund.getReason(),
                refund.getStatus(),
                refund.getCreatedAt()
        );
    }
}
