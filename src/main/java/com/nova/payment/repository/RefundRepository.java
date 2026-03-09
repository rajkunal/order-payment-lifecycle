package com.nova.payment.repository;

import com.nova.payment.entity.RefundEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Repository
public interface RefundRepository extends JpaRepository<RefundEntity, UUID> {

    List<RefundEntity> findByPaymentId(UUID paymentId);

    /**
     * Refunds created on the given date range (event-based reconciliation).
     * Filter by refund.createdAt and order.restaurantId.
     */
    @Query("""
        SELECT r FROM RefundEntity r
        JOIN r.payment p
        JOIN p.order o
        WHERE o.restaurantId = :restaurantId
          AND r.createdAt >= :startTime
          AND r.createdAt < :endTime
    """)
    List<RefundEntity> findRefundsByRestaurantAndDateRange(
            @Param("restaurantId") String restaurantId,
            @Param("startTime") OffsetDateTime startTime,
            @Param("endTime") OffsetDateTime endTime);
}
