package com.nova.payment.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nova.payment.entity.OrderIdempotencyKeyEntity;
import com.nova.payment.exception.IdempotencyConflictException;
import com.nova.payment.repository.OrderIdempotencyKeyRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Optional;

/**
 * Idempotency service scoped to the Order bounded context.
 * Uses its own DB table (order_idempotency_keys) and Redis namespace.
 * Can be extracted into a standalone Order microservice with zero cross-cutting changes.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderIdempotencyService {

    private static final String REDIS_PREFIX = "order-idempotency:";

    private final OrderIdempotencyKeyRepository repository;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    @Value("${nova.idempotency.cache-ttl-hours:24}")
    private int cacheTtlHours;

    public Optional<CachedIdempotencyResponse> checkCache(String key, String requestHash) {
        String cached = redisTemplate.opsForValue().get(REDIS_PREFIX + key);
        if (cached == null) return Optional.empty();

        try {
            CachedIdempotencyResponse response = objectMapper.readValue(cached, CachedIdempotencyResponse.class);
            if (response.requestHash().equals(requestHash)) {
                log.debug("Order idempotency cache hit for key={}", key);
                return Optional.of(response);
            }
            throw new IdempotencyConflictException(key);
        } catch (JsonProcessingException e) {
            log.warn("Corrupt order idempotency cache for key={}, evicting", key);
            redisTemplate.delete(REDIS_PREFIX + key);
            return Optional.empty();
        }
    }

    /**
     * Atomic reserve via INSERT ON CONFLICT DO NOTHING.
     * Returns empty if this thread won the reservation (proceed with business logic).
     * Returns a CachedIdempotencyResponse if the key was already taken.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<CachedIdempotencyResponse> reserve(String key, String requestHash) {
        int inserted = repository.insertIfAbsent(key, requestHash);
        if (inserted == 1) return Optional.empty();

        OrderIdempotencyKeyEntity existing = repository.findByIdempotencyKey(key)
                .orElseThrow(() -> new IllegalStateException("Order idempotency key vanished: " + key));

        if (!existing.getRequestHash().equals(requestHash)) {
            throw new IdempotencyConflictException(key);
        }

        return switch (existing.getStatus()) {
            case "COMPLETED" -> {
                var response = new CachedIdempotencyResponse(
                        existing.getRequestHash(), existing.getResponseBody(), existing.getResponseStatus());
                cacheInRedis(key, response);
                yield Optional.of(response);
            }
            case "PROCESSING" -> {
                log.info("Order idempotency key={} still processing by another request", key);
                yield Optional.of(new CachedIdempotencyResponse(requestHash, null, HttpStatus.CONFLICT.value()));
            }
            default -> {
                repository.resetToProcessing(key);
                yield Optional.empty();
            }
        };
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void complete(String key, String requestHash, String responseBody, int statusCode) {
        repository.complete(key, responseBody, statusCode);
        cacheInRedis(key, new CachedIdempotencyResponse(requestHash, responseBody, statusCode));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void fail(String key) {
        repository.markFailed(key);
    }

    private void cacheInRedis(String key, CachedIdempotencyResponse response) {
        try {
            redisTemplate.opsForValue().set(
                    REDIS_PREFIX + key,
                    objectMapper.writeValueAsString(response),
                    Duration.ofHours(cacheTtlHours));
        } catch (JsonProcessingException e) {
            log.warn("Failed to cache order idempotency response for key={}", key, e);
        }
    }
}
