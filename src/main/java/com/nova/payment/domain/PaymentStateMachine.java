package com.nova.payment.domain;

import java.util.Map;
import java.util.Set;

/**
 * Explicit state machine enforcing legal payment transitions.
 * Any transition not in this map is illegal and will be rejected.
 *
 * State diagram:
 *   CREATED → AUTHORIZED → CAPTURED → PARTIALLY_REFUNDED → REFUNDED
 *                                    └→ REFUNDED (full refund in one step)
 */
public final class PaymentStateMachine {

    private static final Map<OrderStatus, Set<OrderStatus>> ALLOWED_TRANSITIONS = Map.of(
            OrderStatus.CREATED, Set.of(OrderStatus.AUTHORIZED),
            OrderStatus.AUTHORIZED, Set.of(OrderStatus.CAPTURED),
            OrderStatus.CAPTURED, Set.of(OrderStatus.PARTIALLY_REFUNDED, OrderStatus.REFUNDED),
            OrderStatus.PARTIALLY_REFUNDED, Set.of(OrderStatus.PARTIALLY_REFUNDED, OrderStatus.REFUNDED)
    );

    private PaymentStateMachine() {
    }

    public static boolean canTransition(OrderStatus from, OrderStatus to) {
        Set<OrderStatus> allowed = ALLOWED_TRANSITIONS.get(from);
        return allowed != null && allowed.contains(to);
    }

    public static void validateTransition(OrderStatus from, OrderStatus to) {
        if (!canTransition(from, to)) {
            throw new IllegalStateException(
                    "Illegal state transition: %s → %s".formatted(from, to));
        }
    }
}
