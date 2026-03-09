package com.nova.payment.repository;

import com.nova.payment.entity.PaymentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PaymentRepository extends JpaRepository<PaymentEntity, UUID> {

    @Query("SELECT p FROM PaymentEntity p WHERE p.order.id = :orderId")
    Optional<PaymentEntity> findByOrderId(@Param("orderId") UUID orderId);

    @Query("SELECT p FROM PaymentEntity p LEFT JOIN FETCH p.refunds WHERE p.order.id = :orderId")
    Optional<PaymentEntity> findByOrderIdWithRefunds(@Param("orderId") UUID orderId);

    boolean existsByOrderId(UUID orderId);

    /**
     * Payments captured on the given date range (event-based reconciliation).
     * Filter by payment.capturedAt and order.restaurantId.
     */
    @Query("""
        SELECT p FROM PaymentEntity p
        JOIN FETCH p.order o
        WHERE o.restaurantId = :restaurantId
          AND p.capturedAt IS NOT NULL
          AND p.capturedAt >= :startTime
          AND p.capturedAt < :endTime
    """)
    List<PaymentEntity> findPaymentsCapturedByRestaurantAndDateRange(
            @Param("restaurantId") String restaurantId,
            @Param("startTime") OffsetDateTime startTime,
            @Param("endTime") OffsetDateTime endTime);

    /**
     * Payments authorized on the given date range (event-based reconciliation).
     * Filter by payment.createdAt and order.restaurantId.
     */
    @Query("""
        SELECT p FROM PaymentEntity p
        JOIN FETCH p.order o
        WHERE o.restaurantId = :restaurantId
          AND p.createdAt >= :startTime
          AND p.createdAt < :endTime
    """)
    List<PaymentEntity> findPaymentsAuthorizedByRestaurantAndDateRange(
            @Param("restaurantId") String restaurantId,
            @Param("startTime") OffsetDateTime startTime,
            @Param("endTime") OffsetDateTime endTime);
}
