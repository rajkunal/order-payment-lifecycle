package com.nova.payment.exception;

import com.nova.payment.dto.ApiResponse;
import com.nova.payment.util.CorrelationIdHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.stream.Collectors;

/**
 * Safety-net exception handler for errors that bypass the IdempotentExecutor.
 * This covers: validation failures from @Valid, missing required headers,
 * non-idempotent GET endpoints, and any truly unexpected errors.
 *
 * All idempotent write endpoints handle their own errors inside
 * IdempotentExecutor — this handler should rarely be invoked for those paths.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining(", "));
        return respond(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", message);
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingHeader(MissingRequestHeaderException ex) {
        return respond(HttpStatus.BAD_REQUEST, "MISSING_HEADER", ex.getMessage());
    }

    @ExceptionHandler(OrderNotFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleOrderNotFound(OrderNotFoundException ex) {
        log.warn("Order not found: {}", ex.getMessage());
        return respond(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", ex.getMessage());
    }

    @ExceptionHandler(RestaurantNotFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleRestaurantNotFound(RestaurantNotFoundException ex) {
        log.warn("Restaurant not found: {}", ex.getMessage());
        return respond(HttpStatus.NOT_FOUND, "RESTAURANT_NOT_FOUND", ex.getMessage());
    }

    @ExceptionHandler(PaymentNotFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handlePaymentNotFound(PaymentNotFoundException ex) {
        log.warn("Payment not found: {}", ex.getMessage());
        return respond(HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND", ex.getMessage());
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    public ResponseEntity<ApiResponse<Void>> handleIdempotencyConflict(IdempotencyConflictException ex) {
        log.warn("Idempotency conflict: {}", ex.getMessage());
        return respond(HttpStatus.UNPROCESSABLE_ENTITY, "IDEMPOTENCY_CONFLICT", ex.getMessage());
    }

    @ExceptionHandler({ConcurrentModificationException.class, ObjectOptimisticLockingFailureException.class})
    public ResponseEntity<ApiResponse<Void>> handleConcurrentModification(Exception ex) {
        log.warn("Concurrent modification: {}", ex.getMessage());
        return respond(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION",
                "Resource was modified by another request. Please retry.");
    }

    @ExceptionHandler(IllegalPaymentStateException.class)
    public ResponseEntity<ApiResponse<Void>> handleIllegalPaymentState(IllegalPaymentStateException ex) {
        log.warn("Illegal payment state: {}", ex.getMessage());
        return respond(HttpStatus.CONFLICT, "ILLEGAL_PAYMENT_STATE", ex.getMessage());
    }

    @ExceptionHandler(DuplicateAuthorizationException.class)
    public ResponseEntity<ApiResponse<Void>> handleDuplicateAuth(DuplicateAuthorizationException ex) {
        log.warn("Duplicate authorization: {}", ex.getMessage());
        return respond(HttpStatus.CONFLICT, "DUPLICATE_AUTHORIZATION", ex.getMessage());
    }

    @ExceptionHandler(RefundExceedsCaptureException.class)
    public ResponseEntity<ApiResponse<Void>> handleRefundExceeds(RefundExceedsCaptureException ex) {
        log.warn("Refund exceeds capture: {}", ex.getMessage());
        return respond(HttpStatus.UNPROCESSABLE_ENTITY, "REFUND_EXCEEDS_CAPTURE", ex.getMessage());
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ApiResponse<Void>> handleIllegalState(IllegalStateException ex) {
        log.warn("Illegal state: {}", ex.getMessage());
        return respond(HttpStatus.CONFLICT, "ILLEGAL_STATE", ex.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleGeneric(Exception ex) {
        log.error("Unexpected error", ex);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                "An unexpected error occurred");
    }

    private ResponseEntity<ApiResponse<Void>> respond(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status)
                .body(ApiResponse.error(code, message, CorrelationIdHolder.get()));
    }
}
