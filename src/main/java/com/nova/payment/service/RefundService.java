package com.nova.payment.service;

import com.nova.payment.domain.OrderStatus;
import com.nova.payment.domain.PaymentStateMachine;
import com.nova.payment.domain.PaymentStatus;
import com.nova.payment.dto.PaymentResponse;
import com.nova.payment.dto.RefundPaymentRequest;
import com.nova.payment.entity.OrderEntity;
import com.nova.payment.entity.PaymentEntity;
import com.nova.payment.entity.RefundEntity;
import com.nova.payment.exception.*;
import com.nova.payment.mapper.OrderMapper;
import com.nova.payment.repository.OrderRepository;
import com.nova.payment.repository.PaymentRepository;
import com.nova.payment.repository.RefundRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Refund service with partial and full refund support.
 *
 * Concurrency safety for concurrent refunds:
 * - Optimistic locking on PaymentEntity ensures that two concurrent refund
 *   requests cannot both read the same refunded_amount and both succeed.
 * - The DB constraint (refunded_amount <= captured_amount) acts as a final
 *   safety net at the database level.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefundService {

    private final OrderRepository orderRepository;
    private final PaymentRepository paymentRepository;
    private final RefundRepository refundRepository;
    private final OrderMapper orderMapper;

    @Transactional
    public PaymentResponse refundPayment(RefundPaymentRequest request) {
        UUID orderId = request.orderId();
        OrderEntity order = orderRepository.findByIdWithPayment(orderId)
                .orElseThrow(() -> new OrderNotFoundException(orderId));

        PaymentEntity payment = order.getPayment();
        if (payment == null) {
            throw new PaymentNotFoundException(orderId);
        }

        if (payment.getStatus() != PaymentStatus.CAPTURED
                && payment.getStatus() != PaymentStatus.PARTIALLY_REFUNDED) {
            throw new IllegalPaymentStateException(
                    "Payment must be CAPTURED or PARTIALLY_REFUNDED to refund. Current: " + payment.getStatus());
        }

        BigDecimal availableForRefund = payment.getCapturedAmount().subtract(payment.getRefundedAmount());
        if (request.amount().compareTo(availableForRefund) > 0) {
            throw new RefundExceedsCaptureException(request.amount(), availableForRefund);
        }

        BigDecimal newRefundedAmount = payment.getRefundedAmount().add(request.amount());
        boolean isFullRefund = newRefundedAmount.compareTo(payment.getCapturedAmount()) == 0;

        OrderStatus targetStatus = isFullRefund ? OrderStatus.REFUNDED : OrderStatus.PARTIALLY_REFUNDED;
        PaymentStateMachine.validateTransition(order.getStatus(), targetStatus);

        RefundEntity refund = RefundEntity.builder()
                .payment(payment)
                .amount(request.amount())
                .reason(request.reason())
                .status("COMPLETED")
                .build();
        refundRepository.save(refund);

        payment.setRefundedAmount(newRefundedAmount);
        payment.setStatus(isFullRefund ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED);

        try {
            paymentRepository.save(payment);
        } catch (ObjectOptimisticLockingFailureException e) {
            throw new ConcurrentModificationException(
                    "Concurrent refund detected for order " + orderId);
        }

        order.setStatus(targetStatus);
        orderRepository.save(order);

        log.info("Refunded payment={} for order={} amount={} total_refunded={} full={}",
                payment.getId(), orderId, request.amount(), newRefundedAmount, isFullRefund);

        PaymentEntity refreshed = paymentRepository.findByOrderIdWithRefunds(orderId)
                .orElseThrow(() -> new PaymentNotFoundException(orderId));
        return orderMapper.toPaymentResponse(refreshed);
    }
}
