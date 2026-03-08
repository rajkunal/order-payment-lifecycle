package com.nova.payment.service;

import com.nova.payment.domain.OrderStatus;
import com.nova.payment.domain.PaymentStateMachine;
import com.nova.payment.domain.PaymentStatus;
import com.nova.payment.dto.AuthorizePaymentRequest;
import com.nova.payment.dto.CapturePaymentRequest;
import com.nova.payment.dto.PaymentResponse;
import com.nova.payment.entity.OrderEntity;
import com.nova.payment.entity.PaymentEntity;
import com.nova.payment.exception.*;
import com.nova.payment.mapper.OrderMapper;
import com.nova.payment.repository.OrderRepository;
import com.nova.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Payment orchestration service.
 *
 * Concurrency strategy:
 * - Optimistic locking via @Version on PaymentEntity prevents double-capture.
 *   When two concurrent capture requests hit the DB, the second one gets a stale
 *   version and throws ObjectOptimisticLockingFailureException, which we surface
 *   as a 409 Conflict.
 * - The payment status column acts as a state guard: only AUTHORIZED payments
 *   can be captured, so even if locking somehow missed, the state machine
 *   rejects illegal transitions.
 * - DB constraint (UNIQUE on order_id in payments) prevents duplicate authorizations.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    private final OrderRepository orderRepository;
    private final PaymentRepository paymentRepository;
    private final OrderMapper orderMapper;

    @Transactional
    public PaymentResponse authorizePayment(AuthorizePaymentRequest request) {
        UUID orderId = request.orderId();
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException(orderId));

        if (paymentRepository.existsByOrderId(orderId)) {
            throw new DuplicateAuthorizationException(orderId);
        }

        PaymentStateMachine.validateTransition(order.getStatus(), OrderStatus.AUTHORIZED);

        PaymentEntity payment = PaymentEntity.builder()
                .order(order)
                .authorizedAmount(order.getAmount())
                .currency(order.getCurrency())
                .status(PaymentStatus.AUTHORIZED)
                .authorizationCode(generateAuthCode())
                .build();

        payment = paymentRepository.save(payment);

        order.setStatus(OrderStatus.AUTHORIZED);
        order.setPayment(payment);
        orderRepository.save(order);

        log.info("Authorized payment={} for order={} amount={}",
                payment.getId(), orderId, payment.getAuthorizedAmount());

        return orderMapper.toPaymentResponse(payment);
    }

    /**
     * Capture payment. Protected by:
     * 1. State machine: only AUTHORIZED → CAPTURED is allowed
     * 2. Optimistic lock: concurrent captures race on version column
     * 3. Status check: second capture finds CAPTURED status and rejects
     *
     * Scenario with two simultaneous capture requests:
     * - T1 reads payment (version=0, status=AUTHORIZED)
     * - T2 reads payment (version=0, status=AUTHORIZED)
     * - T1 sets CAPTURED, saves → version becomes 1 → succeeds
     * - T2 sets CAPTURED, saves → version mismatch → OptimisticLockException → 409
     */
    @Transactional
    public PaymentResponse capturePayment(CapturePaymentRequest request) {
        UUID orderId = request.orderId();
        OrderEntity order = orderRepository.findByIdWithPayment(orderId)
                .orElseThrow(() -> new OrderNotFoundException(orderId));

        PaymentEntity payment = order.getPayment();
        if (payment == null) {
            throw new PaymentNotFoundException(orderId);
        }

        PaymentStateMachine.validateTransition(order.getStatus(), OrderStatus.CAPTURED);

        if (payment.getStatus() != PaymentStatus.AUTHORIZED) {
            throw new IllegalPaymentStateException(
                    "Payment must be AUTHORIZED to capture. Current: " + payment.getStatus());
        }

        payment.setStatus(PaymentStatus.CAPTURED);
        payment.setCapturedAmount(payment.getAuthorizedAmount());
        payment.setCapturedAt(OffsetDateTime.now());

        try {
            paymentRepository.save(payment);
        } catch (ObjectOptimisticLockingFailureException e) {
            throw new ConcurrentModificationException(
                    "Concurrent capture detected for order " + orderId);
        }

        order.setStatus(OrderStatus.CAPTURED);
        orderRepository.save(order);

        log.info("Captured payment={} for order={} amount={}",
                payment.getId(), orderId, payment.getCapturedAmount());

        return orderMapper.toPaymentResponse(payment);
    }

    private String generateAuthCode() {
        return "AUTH-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
}
