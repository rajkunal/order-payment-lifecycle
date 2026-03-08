package com.nova.payment.repository;

import com.nova.payment.entity.OrderIdempotencyKeyEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface OrderIdempotencyKeyRepository extends JpaRepository<OrderIdempotencyKeyEntity, UUID> {

    Optional<OrderIdempotencyKeyEntity> findByIdempotencyKey(String idempotencyKey);

    @Modifying
    @Query(value = """
        INSERT INTO order_idempotency_keys
            (id, idempotency_key, request_hash, status, created_at, expires_at)
        VALUES
            (uuid_generate_v4(), :key, :hash, 'PROCESSING', now(), now() + INTERVAL '24 hours')
        ON CONFLICT (idempotency_key) DO NOTHING
    """, nativeQuery = true)
    int insertIfAbsent(@Param("key") String key, @Param("hash") String hash);

    @Modifying
    @Query("""
        UPDATE OrderIdempotencyKeyEntity e
        SET e.responseBody = :responseBody, e.responseStatus = :statusCode, e.status = 'COMPLETED'
        WHERE e.idempotencyKey = :key
    """)
    void complete(@Param("key") String key, @Param("responseBody") String responseBody, @Param("statusCode") int statusCode);

    @Modifying
    @Query("UPDATE OrderIdempotencyKeyEntity e SET e.status = 'PROCESSING' WHERE e.idempotencyKey = :key AND e.status = 'FAILED'")
    void resetToProcessing(@Param("key") String key);

    @Modifying
    @Query("UPDATE OrderIdempotencyKeyEntity e SET e.status = 'FAILED' WHERE e.idempotencyKey = :key")
    void markFailed(@Param("key") String key);

    @Modifying
    @Query("DELETE FROM OrderIdempotencyKeyEntity e WHERE e.expiresAt < :now")
    int deleteExpired(@Param("now") OffsetDateTime now);
}
