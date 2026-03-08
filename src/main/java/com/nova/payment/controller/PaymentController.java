package com.nova.payment.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nova.payment.dto.*;
import com.nova.payment.exception.*;
import com.nova.payment.idempotency.CachedIdempotencyResponse;
import com.nova.payment.idempotency.PaymentIdempotencyService;
import com.nova.payment.service.PaymentService;
import com.nova.payment.service.RefundService;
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
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.*;

import java.util.Optional;

@Slf4j
@RestController
@RequestMapping("/payments")
@RequiredArgsConstructor
@Tag(name = "Payments", description = "Payment lifecycle endpoints")
public class PaymentController {

    private final PaymentService paymentService;
    private final RefundService refundService;
    private final PaymentIdempotencyService idempotency;
    private final ObjectMapper objectMapper;

    @PostMapping("/authorize")
    @Operation(summary = "Authorize payment for an order (idempotent)")
    public ResponseEntity<ApiResponse<PaymentResponse>> authorizePayment(
            @Parameter(description = "Required idempotency key")
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AuthorizePaymentRequest request) {

        String correlationId = CorrelationIdHolder.get();
        log.info("POST /payments/authorize orderId={} idempotencyKey={}", request.orderId(), idempotencyKey);

        String requestHash = RequestHashUtil.hash(serialize(request));

        Optional<CachedIdempotencyResponse> cached = idempotency.checkCache(idempotencyKey, requestHash);
        if (cached.isPresent()) return toResponse(cached.get(), correlationId);

        Optional<CachedIdempotencyResponse> reserved = idempotency.reserve(idempotencyKey, requestHash, "AUTHORIZE");
        if (reserved.isPresent()) return toResponse(reserved.get(), correlationId);

        try {
            PaymentResponse payment = paymentService.authorizePayment(request);
            ApiResponse<PaymentResponse> body = ApiResponse.ok(payment, correlationId);
            idempotency.complete(idempotencyKey, requestHash, serialize(body), HttpStatus.OK.value());
            log.info("POST /payments/authorize completed paymentId={} orderId={}", payment.paymentId(), request.orderId());
            return ResponseEntity.ok(body);

        } catch (OrderNotFoundException e) {
            return completeDeterministicError(idempotencyKey, requestHash, correlationId,
                    HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", e.getMessage());

        } catch (DuplicateAuthorizationException e) {
            return completeDeterministicError(idempotencyKey, requestHash, correlationId,
                    HttpStatus.CONFLICT, "DUPLICATE_AUTHORIZATION", e.getMessage());

        } catch (IllegalStateException e) {
            return completeDeterministicError(idempotencyKey, requestHash, correlationId,
                    HttpStatus.CONFLICT, "ILLEGAL_STATE", e.getMessage());

        } catch (Exception e) {
            log.error("POST /payments/authorize unexpected error orderId={} key={}", request.orderId(), idempotencyKey, e);
            idempotency.fail(idempotencyKey);
            return errorResponse(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                    "An unexpected error occurred. Please retry.", correlationId);
        }
    }

    @PostMapping("/capture")
    @Operation(summary = "Capture an authorized payment")
    public ResponseEntity<ApiResponse<PaymentResponse>> capturePayment(
            @Parameter(description = "Required idempotency key")
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CapturePaymentRequest request) {

        String correlationId = CorrelationIdHolder.get();
        log.info("POST /payments/capture orderId={} idempotencyKey={}", request.orderId(), idempotencyKey);

        String requestHash = RequestHashUtil.hash(serialize(request));

        Optional<CachedIdempotencyResponse> cached = idempotency.checkCache(idempotencyKey, requestHash);
        if (cached.isPresent()) return toResponse(cached.get(), correlationId);

        Optional<CachedIdempotencyResponse> reserved = idempotency.reserve(idempotencyKey, requestHash, "CAPTURE");
        if (reserved.isPresent()) return toResponse(reserved.get(), correlationId);

        try {
            PaymentResponse payment = paymentService.capturePayment(request);
            ApiResponse<PaymentResponse> body = ApiResponse.ok(payment, correlationId);
            idempotency.complete(idempotencyKey, requestHash, serialize(body), HttpStatus.OK.value());
            log.info("POST /payments/capture completed orderId={} amount={}", request.orderId(), payment.capturedAmount());
            return ResponseEntity.ok(body);

        } catch (OrderNotFoundException e) {
            return completeDeterministicError(idempotencyKey, requestHash, correlationId,
                    HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", e.getMessage());

        } catch (PaymentNotFoundException e) {
            return completeDeterministicError(idempotencyKey, requestHash, correlationId,
                    HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND", e.getMessage());

        } catch (IllegalPaymentStateException | IllegalStateException e) {
            return completeDeterministicError(idempotencyKey, requestHash, correlationId,
                    HttpStatus.CONFLICT, "ILLEGAL_PAYMENT_STATE", e.getMessage());

        } catch (ConcurrentModificationException | ObjectOptimisticLockingFailureException e) {
            log.warn("POST /payments/capture concurrent conflict orderId={} key={}", request.orderId(), idempotencyKey);
            idempotency.fail(idempotencyKey);
            return errorResponse(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION",
                    "Resource was modified by another request. Please retry.", correlationId);

        } catch (Exception e) {
            log.error("POST /payments/capture unexpected error orderId={} key={}", request.orderId(), idempotencyKey, e);
            idempotency.fail(idempotencyKey);
            return errorResponse(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                    "An unexpected error occurred. Please retry.", correlationId);
        }
    }

    @PostMapping("/refund")
    @Operation(summary = "Refund a captured payment (partial or full)")
    public ResponseEntity<ApiResponse<PaymentResponse>> refundPayment(
            @Parameter(description = "Required idempotency key")
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody RefundPaymentRequest request) {

        String correlationId = CorrelationIdHolder.get();
        log.info("POST /payments/refund orderId={} amount={} idempotencyKey={}",
                request.orderId(), request.amount(), idempotencyKey);

        String requestHash = RequestHashUtil.hash(serialize(request));

        Optional<CachedIdempotencyResponse> cached = idempotency.checkCache(idempotencyKey, requestHash);
        if (cached.isPresent()) return toResponse(cached.get(), correlationId);

        Optional<CachedIdempotencyResponse> reserved = idempotency.reserve(idempotencyKey, requestHash, "REFUND");
        if (reserved.isPresent()) return toResponse(reserved.get(), correlationId);

        try {
            PaymentResponse payment = refundService.refundPayment(request);
            ApiResponse<PaymentResponse> body = ApiResponse.ok(payment, correlationId);
            idempotency.complete(idempotencyKey, requestHash, serialize(body), HttpStatus.OK.value());
            log.info("POST /payments/refund completed orderId={} refundedAmount={}", request.orderId(), payment.refundedAmount());
            return ResponseEntity.ok(body);

        } catch (OrderNotFoundException e) {
            return completeDeterministicError(idempotencyKey, requestHash, correlationId,
                    HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", e.getMessage());

        } catch (PaymentNotFoundException e) {
            return completeDeterministicError(idempotencyKey, requestHash, correlationId,
                    HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND", e.getMessage());

        } catch (IllegalPaymentStateException | IllegalStateException e) {
            return completeDeterministicError(idempotencyKey, requestHash, correlationId,
                    HttpStatus.CONFLICT, "ILLEGAL_PAYMENT_STATE", e.getMessage());

        } catch (RefundExceedsCaptureException e) {
            return completeDeterministicError(idempotencyKey, requestHash, correlationId,
                    HttpStatus.UNPROCESSABLE_ENTITY, "REFUND_EXCEEDS_CAPTURE", e.getMessage());

        } catch (ConcurrentModificationException | ObjectOptimisticLockingFailureException e) {
            log.warn("POST /payments/refund concurrent conflict orderId={} key={}", request.orderId(), idempotencyKey);
            idempotency.fail(idempotencyKey);
            return errorResponse(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION",
                    "Resource was modified by another request. Please retry.", correlationId);

        } catch (Exception e) {
            log.error("POST /payments/refund unexpected error orderId={} key={}", request.orderId(), idempotencyKey, e);
            idempotency.fail(idempotencyKey);
            return errorResponse(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                    "An unexpected error occurred. Please retry.", correlationId);
        }
    }

    // -- private helpers scoped to this controller --

    private ResponseEntity<ApiResponse<PaymentResponse>> completeDeterministicError(
            String key, String hash, String correlationId, HttpStatus status, String code, String message) {
        log.warn("Deterministic error for payment key={}: [{}] {}", key, code, message);
        ApiResponse<PaymentResponse> body = ApiResponse.error(code, message, correlationId);
        idempotency.complete(key, hash, serialize(body), status.value());
        return ResponseEntity.status(status).body(body);
    }

    private ResponseEntity<ApiResponse<PaymentResponse>> errorResponse(
            HttpStatus status, String code, String message, String correlationId) {
        return ResponseEntity.status(status).body(ApiResponse.error(code, message, correlationId));
    }

    @SuppressWarnings("unchecked")
    private ResponseEntity<ApiResponse<PaymentResponse>> toResponse(CachedIdempotencyResponse cached, String correlationId) {
        if (cached.responseBody() == null) {
            return ResponseEntity.status(cached.statusCode())
                    .body(ApiResponse.error("PROCESSING", "Request is still being processed", correlationId));
        }
        try {
            ApiResponse<PaymentResponse> body = objectMapper.readValue(cached.responseBody(), ApiResponse.class);
            return ResponseEntity.status(cached.statusCode()).body(body);
        } catch (JsonProcessingException e) {
            log.error("Failed to deserialize stored payment response", e);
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
