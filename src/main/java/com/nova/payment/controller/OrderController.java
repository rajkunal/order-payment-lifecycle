package com.nova.payment.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nova.payment.dto.ApiResponse;
import com.nova.payment.dto.CreateOrderRequest;
import com.nova.payment.dto.OrderResponse;
import com.nova.payment.idempotency.CachedIdempotencyResponse;
import com.nova.payment.idempotency.OrderIdempotencyService;
import com.nova.payment.exception.RestaurantNotFoundException;
import com.nova.payment.service.OrderService;
import com.nova.payment.util.CorrelationIdHolder;
import com.nova.payment.util.RequestHashUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Optional;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/orders")
@RequiredArgsConstructor
@Tag(name = "Orders", description = "Order management endpoints")
public class OrderController {

    private final OrderService orderService;
    private final OrderIdempotencyService idempotency;
    private final ObjectMapper objectMapper;

    @PostMapping
    @Operation(summary = "Create a new order")
    public ResponseEntity<ApiResponse<OrderResponse>> createOrder(
            @Parameter(description = "Required idempotency key for safe retries")
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request) {

        String correlationId = CorrelationIdHolder.get();
        log.info("POST /orders restaurant={} amount={} idempotencyKey={}",
                request.restaurantId(), request.amount(), idempotencyKey);

        String requestHash = RequestHashUtil.hash(serialize(request));

        Optional<CachedIdempotencyResponse> cached = idempotency.checkCache(idempotencyKey, requestHash);
        if (cached.isPresent()) {
            log.info("POST /orders idempotency cache hit key={}", idempotencyKey);
            return toResponse(cached.get(), correlationId);
        }

        Optional<CachedIdempotencyResponse> reserved = idempotency.reserve(idempotencyKey, requestHash);
        if (reserved.isPresent()) {
            log.info("POST /orders idempotency key already reserved key={}", idempotencyKey);
            return toResponse(reserved.get(), correlationId);
        }

        try {
            OrderResponse order = orderService.createOrder(request);
            ApiResponse<OrderResponse> body = ApiResponse.ok(order, correlationId);
            idempotency.complete(idempotencyKey, requestHash, serialize(body), HttpStatus.CREATED.value());
            log.info("POST /orders completed orderId={}", order.orderId());
            return ResponseEntity.status(HttpStatus.CREATED).body(body);

        } catch (RestaurantNotFoundException e) {
            log.warn("POST /orders restaurant not found={}", request.restaurantId());
            return completeDeterministicError(idempotencyKey, requestHash, correlationId,
                    HttpStatus.NOT_FOUND, "RESTAURANT_NOT_FOUND", e.getMessage());

        } catch (Exception e) {
            log.error("POST /orders unexpected error key={}", idempotencyKey, e);
            idempotency.fail(idempotencyKey);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiResponse.error("INTERNAL_ERROR", "An unexpected error occurred. Please retry.", correlationId));
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get order with full payment lifecycle history")
    public ResponseEntity<ApiResponse<OrderResponse>> getOrder(@PathVariable UUID id) {
        log.info("GET /orders/{}", id);
        OrderResponse order = orderService.getOrder(id);
        return ResponseEntity.ok(ApiResponse.ok(order, CorrelationIdHolder.get()));
    }

    private ResponseEntity<ApiResponse<OrderResponse>> completeDeterministicError(
            String key, String hash, String correlationId, HttpStatus status, String code, String message) {
        log.warn("Deterministic error for order idempotency key={}: [{}] {}", key, code, message);
        ApiResponse<OrderResponse> body = ApiResponse.error(code, message, correlationId);
        idempotency.complete(key, hash, serialize(body), status.value());
        return ResponseEntity.status(status).body(body);
    }

    @SuppressWarnings("unchecked")
    private ResponseEntity<ApiResponse<OrderResponse>> toResponse(CachedIdempotencyResponse cached, String correlationId) {
        if (cached.responseBody() == null) {
            return ResponseEntity.status(cached.statusCode())
                    .body(ApiResponse.error("PROCESSING", "Request is still being processed", correlationId));
        }
        try {
            ApiResponse<OrderResponse> body = objectMapper.readValue(cached.responseBody(), ApiResponse.class);
            return ResponseEntity.status(cached.statusCode()).body(body);
        } catch (JsonProcessingException e) {
            log.error("Failed to deserialize stored order response", e);
            return ResponseEntity.status(cached.statusCode()).build();
        }
    }

    private String serialize(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Serialization failed", e);
        }
    }
}
