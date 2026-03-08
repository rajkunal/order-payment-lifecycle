package com.nova.payment.idempotency;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nova.payment.entity.OrderIdempotencyKeyEntity;
import com.nova.payment.exception.IdempotencyConflictException;
import com.nova.payment.repository.OrderIdempotencyKeyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class OrderIdempotencyServiceTest {

    @Mock
    private OrderIdempotencyKeyRepository repository;
    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;

    private OrderIdempotencyService service;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        service = new OrderIdempotencyService(repository, redisTemplate, objectMapper);
        ReflectionTestUtils.setField(service, "cacheTtlHours", 24);
        // lenient: not every test calls into Redis, but those that do need this chain
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    // ── checkCache ─────────────────────────────────────────────────────────────

    @Test
    void checkCache_shouldReturnEmpty_whenCacheMiss() {
        when(valueOperations.get("order-idempotency:key-1")).thenReturn(null);

        Optional<CachedIdempotencyResponse> result = service.checkCache("key-1", "hash-abc");

        assertThat(result).isEmpty();
    }

    @Test
    void checkCache_shouldReturnCachedResponse_whenCacheHitWithSameHash() throws Exception {
        CachedIdempotencyResponse stored = new CachedIdempotencyResponse("hash-abc", "{\"success\":true}", 201);
        when(valueOperations.get("order-idempotency:key-1")).thenReturn(objectMapper.writeValueAsString(stored));

        Optional<CachedIdempotencyResponse> result = service.checkCache("key-1", "hash-abc");

        assertThat(result).isPresent();
        assertThat(result.get().statusCode()).isEqualTo(201);
        assertThat(result.get().responseBody()).isEqualTo("{\"success\":true}");
    }

    @Test
    void checkCache_shouldThrowConflict_whenCacheHitWithDifferentHash() throws Exception {
        CachedIdempotencyResponse stored = new CachedIdempotencyResponse("hash-original", "body", 200);
        when(valueOperations.get("order-idempotency:key-1")).thenReturn(objectMapper.writeValueAsString(stored));

        assertThatThrownBy(() -> service.checkCache("key-1", "hash-different"))
                .isInstanceOf(IdempotencyConflictException.class);
    }

    @Test
    void checkCache_shouldEvictAndReturnEmpty_whenCacheHasCorruptJson() {
        when(valueOperations.get("order-idempotency:key-1")).thenReturn("{invalid json]]");

        Optional<CachedIdempotencyResponse> result = service.checkCache("key-1", "hash-abc");

        assertThat(result).isEmpty();
        verify(redisTemplate).delete("order-idempotency:key-1");
    }

    // ── reserve ────────────────────────────────────────────────────────────────

    @Test
    void reserve_shouldReturnEmpty_whenThisThreadWinsInsert() {
        when(repository.insertIfAbsent("key-1", "hash-abc")).thenReturn(1);

        Optional<CachedIdempotencyResponse> result = service.reserve("key-1", "hash-abc");

        assertThat(result).isEmpty();
        verify(repository, never()).findByIdempotencyKey(any());
    }

    @Test
    void reserve_shouldReturnStoredResponse_whenKeyAlreadyCompleted() throws Exception {
        when(repository.insertIfAbsent("key-1", "hash-abc")).thenReturn(0);
        when(repository.findByIdempotencyKey("key-1")).thenReturn(Optional.of(
                buildEntity("key-1", "hash-abc", "COMPLETED", "{\"success\":true}", 200)));

        Optional<CachedIdempotencyResponse> result = service.reserve("key-1", "hash-abc");

        assertThat(result).isPresent();
        assertThat(result.get().statusCode()).isEqualTo(200);
        assertThat(result.get().responseBody()).isEqualTo("{\"success\":true}");
        // verify it was also written to Redis cache
        verify(valueOperations).set(eq("order-idempotency:key-1"), anyString(), any());
    }

    @Test
    void reserve_shouldReturnProcessingResponse_whenKeyIsStillProcessing() {
        when(repository.insertIfAbsent("key-1", "hash-abc")).thenReturn(0);
        when(repository.findByIdempotencyKey("key-1")).thenReturn(Optional.of(
                buildEntity("key-1", "hash-abc", "PROCESSING", null, null)));

        Optional<CachedIdempotencyResponse> result = service.reserve("key-1", "hash-abc");

        assertThat(result).isPresent();
        assertThat(result.get().responseBody()).isNull();
        assertThat(result.get().statusCode()).isEqualTo(409);
    }

    @Test
    void reserve_shouldReturnEmpty_whenKeyFailedAndAllowsRetry() {
        when(repository.insertIfAbsent("key-1", "hash-abc")).thenReturn(0);
        when(repository.findByIdempotencyKey("key-1")).thenReturn(Optional.of(
                buildEntity("key-1", "hash-abc", "FAILED", null, null)));

        Optional<CachedIdempotencyResponse> result = service.reserve("key-1", "hash-abc");

        assertThat(result).isEmpty();
        verify(repository).resetToProcessing("key-1");
    }

    @Test
    void reserve_shouldThrowConflict_whenHashMismatch() {
        when(repository.insertIfAbsent("key-1", "hash-new")).thenReturn(0);
        when(repository.findByIdempotencyKey("key-1")).thenReturn(Optional.of(
                buildEntity("key-1", "hash-original", "COMPLETED", null, null)));

        assertThatThrownBy(() -> service.reserve("key-1", "hash-new"))
                .isInstanceOf(IdempotencyConflictException.class);
    }

    // ── complete / fail ────────────────────────────────────────────────────────

    @Test
    void complete_shouldPersistAndCacheResponse() {
        service.complete("key-1", "hash-abc", "{\"success\":true}", 201);

        verify(repository).complete("key-1", "{\"success\":true}", 201);
        verify(valueOperations).set(eq("order-idempotency:key-1"), anyString(), any());
    }

    @Test
    void fail_shouldMarkKeyAsFailed() {
        service.fail("key-1");

        verify(repository).markFailed("key-1");
    }

    // ── helper ─────────────────────────────────────────────────────────────────

    private OrderIdempotencyKeyEntity buildEntity(
            String key, String hash, String status, String responseBody, Integer statusCode) {
        OrderIdempotencyKeyEntity entity = new OrderIdempotencyKeyEntity();
        entity.setIdempotencyKey(key);
        entity.setRequestHash(hash);
        entity.setStatus(status);
        entity.setResponseBody(responseBody);
        entity.setResponseStatus(statusCode);
        return entity;
    }
}
