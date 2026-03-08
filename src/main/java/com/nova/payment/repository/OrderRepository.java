package com.nova.payment.repository;

import com.nova.payment.entity.OrderEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface OrderRepository extends JpaRepository<OrderEntity, UUID> {

    @Query("SELECT o FROM OrderEntity o LEFT JOIN FETCH o.payment WHERE o.id = :id")
    Optional<OrderEntity> findByIdWithPayment(@Param("id") UUID id);

    @Query("""
        SELECT o FROM OrderEntity o
        LEFT JOIN FETCH o.payment p
        LEFT JOIN FETCH p.refunds
        WHERE o.id = :id
    """)
    Optional<OrderEntity> findByIdWithFullHistory(@Param("id") UUID id);

    @Query("""
        SELECT o FROM OrderEntity o
        LEFT JOIN FETCH o.payment p
        LEFT JOIN FETCH p.refunds
        WHERE o.restaurantId = :restaurantId
          AND o.createdAt >= :startTime
          AND o.createdAt < :endTime
    """)
    List<OrderEntity> findByRestaurantAndDateRange(
            @Param("restaurantId") String restaurantId,
            @Param("startTime") OffsetDateTime startTime,
            @Param("endTime") OffsetDateTime endTime);

    @Query("SELECT o.restaurantTimezone FROM OrderEntity o WHERE o.restaurantId = :restaurantId ORDER BY o.createdAt DESC LIMIT 1")
    Optional<String> findRestaurantTimezone(@Param("restaurantId") String restaurantId);
}
