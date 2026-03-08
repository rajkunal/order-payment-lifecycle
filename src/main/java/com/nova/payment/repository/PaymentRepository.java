package com.nova.payment.repository;

import com.nova.payment.entity.PaymentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface PaymentRepository extends JpaRepository<PaymentEntity, UUID> {

    @Query("SELECT p FROM PaymentEntity p WHERE p.order.id = :orderId")
    Optional<PaymentEntity> findByOrderId(@Param("orderId") UUID orderId);

    @Query("SELECT p FROM PaymentEntity p LEFT JOIN FETCH p.refunds WHERE p.order.id = :orderId")
    Optional<PaymentEntity> findByOrderIdWithRefunds(@Param("orderId") UUID orderId);

    boolean existsByOrderId(UUID orderId);
}
