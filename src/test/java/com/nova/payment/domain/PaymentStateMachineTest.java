package com.nova.payment.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentStateMachineTest {

    @ParameterizedTest
    @MethodSource("validTransitions")
    void shouldAllowValidTransitions(OrderStatus from, OrderStatus to) {
        assertThat(PaymentStateMachine.canTransition(from, to)).isTrue();
    }

    @ParameterizedTest
    @MethodSource("invalidTransitions")
    void shouldBlockInvalidTransitions(OrderStatus from, OrderStatus to) {
        assertThat(PaymentStateMachine.canTransition(from, to)).isFalse();
    }

    @Test
    void shouldThrowOnInvalidTransition() {
        assertThatThrownBy(() -> PaymentStateMachine.validateTransition(
                OrderStatus.CREATED, OrderStatus.CAPTURED))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Illegal state transition");
    }

    static Stream<Arguments> validTransitions() {
        return Stream.of(
                Arguments.of(OrderStatus.CREATED, OrderStatus.AUTHORIZED),
                Arguments.of(OrderStatus.AUTHORIZED, OrderStatus.CAPTURED),
                Arguments.of(OrderStatus.CAPTURED, OrderStatus.PARTIALLY_REFUNDED),
                Arguments.of(OrderStatus.CAPTURED, OrderStatus.REFUNDED),
                Arguments.of(OrderStatus.PARTIALLY_REFUNDED, OrderStatus.PARTIALLY_REFUNDED),
                Arguments.of(OrderStatus.PARTIALLY_REFUNDED, OrderStatus.REFUNDED)
        );
    }

    static Stream<Arguments> invalidTransitions() {
        return Stream.of(
                Arguments.of(OrderStatus.CREATED, OrderStatus.CAPTURED),
                Arguments.of(OrderStatus.CREATED, OrderStatus.REFUNDED),
                Arguments.of(OrderStatus.AUTHORIZED, OrderStatus.REFUNDED),
                Arguments.of(OrderStatus.AUTHORIZED, OrderStatus.CREATED),
                Arguments.of(OrderStatus.CAPTURED, OrderStatus.AUTHORIZED),
                Arguments.of(OrderStatus.CAPTURED, OrderStatus.CREATED),
                Arguments.of(OrderStatus.REFUNDED, OrderStatus.CAPTURED),
                Arguments.of(OrderStatus.REFUNDED, OrderStatus.CREATED)
        );
    }
}
