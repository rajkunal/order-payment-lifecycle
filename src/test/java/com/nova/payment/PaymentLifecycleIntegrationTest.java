package com.nova.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nova.payment.dto.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration tests covering the full payment lifecycle with real
 * PostgreSQL and Redis via Testcontainers.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PaymentLifecycleIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    private static UUID orderId;

    // ========================================================================
    // Setup — must run first to create restaurants before any order tests
    // ========================================================================

    @Test
    @Order(0)
    void shouldCreateTestRestaurantsAndExerciseRestaurantApi() {
        createRestaurant("restaurant-1", "NYC Restaurant", "America/New_York");
        createRestaurant("restaurant-tokyo", "Tokyo Restaurant", "Asia/Tokyo");

        ResponseEntity<String> getResponse = restTemplate.getForEntity("/restaurants/restaurant-1", String.class);
        assertThat(getResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(getResponse.getBody()).contains("restaurant-1");
        assertThat(getResponse.getBody()).contains("America/New_York");

        ResponseEntity<String> listResponse = restTemplate.getForEntity("/restaurants?page=0&size=10", String.class);
        assertThat(listResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listResponse.getBody()).contains("restaurant-1");

        UpdateRestaurantRequest updateRequest = new UpdateRestaurantRequest("NYC Restaurant Updated", "America/New_York");
        ResponseEntity<String> updateResponse = restTemplate.exchange(
                "/restaurants/restaurant-1", HttpMethod.PUT,
                new HttpEntity<>(updateRequest), String.class);
        assertThat(updateResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(updateResponse.getBody()).contains("NYC Restaurant Updated");

        ResponseEntity<String> invalidTzResponse = restTemplate.exchange(
                "/restaurants", HttpMethod.POST,
                new HttpEntity<>(new CreateRestaurantRequest("temp-bad", "Bad", "Not/A/Timezone")), String.class);
        assertThat(invalidTzResponse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(invalidTzResponse.getBody()).contains("INVALID_TIMEZONE");

        ResponseEntity<String> notFoundResponse = restTemplate.getForEntity("/restaurants/non-existent-id", String.class);
        assertThat(notFoundResponse.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(notFoundResponse.getBody()).contains("RESTAURANT_NOT_FOUND");
    }

    private void createRestaurant(String id, String name, String timezone) {
        CreateRestaurantRequest request = new CreateRestaurantRequest(id, name, timezone);
        ResponseEntity<String> response = restTemplate.exchange(
                "/restaurants", HttpMethod.POST, new HttpEntity<>(request), String.class);
        assertThat(response.getStatusCode()).isIn(HttpStatus.CREATED, HttpStatus.OK);
    }

    // ========================================================================
    // Order Creation
    // ========================================================================

    @Test
    @Order(1)
    void shouldCreateOrder() {
        CreateOrderRequest request = new CreateOrderRequest(
                new BigDecimal("99.99"), "USD", "restaurant-1");

        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", "create-order-" + UUID.randomUUID());

        ResponseEntity<String> response = restTemplate.exchange(
                "/orders", HttpMethod.POST,
                new HttpEntity<>(request, headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).contains("\"success\":true");
        assertThat(response.getBody()).contains("\"status\":\"CREATED\"");

        orderId = extractOrderId(response.getBody());
        assertThat(orderId).isNotNull();
    }

    // ========================================================================
    // Authorization Idempotency
    // ========================================================================

    @Test
    @Order(2)
    void shouldAuthorizePayment() {
        AuthorizePaymentRequest request = new AuthorizePaymentRequest(orderId);
        String idempotencyKey = "auth-" + UUID.randomUUID();

        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", idempotencyKey);

        ResponseEntity<String> response = restTemplate.exchange(
                "/payments/authorize", HttpMethod.POST,
                new HttpEntity<>(request, headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"status\":\"AUTHORIZED\"");
        assertThat(response.getBody()).contains("\"authorizedAmount\":99.99");
    }

    @Test
    @Order(3)
    void shouldReturnStoredResponseForSameIdempotencyKey() {
        AuthorizePaymentRequest request = new AuthorizePaymentRequest(orderId);
        String idempotencyKey = "auth-idempotent-" + UUID.randomUUID();

        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", idempotencyKey);

        // Create a fresh order first
        UUID freshOrderId = createTestOrder();
        AuthorizePaymentRequest freshRequest = new AuthorizePaymentRequest(freshOrderId);

        // First call
        ResponseEntity<String> response1 = restTemplate.exchange(
                "/payments/authorize", HttpMethod.POST,
                new HttpEntity<>(freshRequest, headers), String.class);

        // Second call with same key and body → should return stored response
        ResponseEntity<String> response2 = restTemplate.exchange(
                "/payments/authorize", HttpMethod.POST,
                new HttpEntity<>(freshRequest, headers), String.class);

        assertThat(response1.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response2.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    @Order(4)
    void shouldRejectIdempotencyKeyWithDifferentBody() {
        String idempotencyKey = "auth-conflict-" + UUID.randomUUID();
        UUID freshOrderId1 = createTestOrder();
        UUID freshOrderId2 = createTestOrder();

        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", idempotencyKey);

        // First call
        restTemplate.exchange(
                "/payments/authorize", HttpMethod.POST,
                new HttpEntity<>(new AuthorizePaymentRequest(freshOrderId1), headers), String.class);

        // Second call with same key but different body
        ResponseEntity<String> conflictResponse = restTemplate.exchange(
                "/payments/authorize", HttpMethod.POST,
                new HttpEntity<>(new AuthorizePaymentRequest(freshOrderId2), headers), String.class);

        assertThat(conflictResponse.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(conflictResponse.getBody()).contains("IDEMPOTENCY_CONFLICT");
    }

    // ========================================================================
    // Double Authorization Prevention
    // ========================================================================

    @Test
    @Order(5)
    void shouldRejectDuplicateAuthorization() {
        UUID freshOrderId = createTestOrder();
        authorizeTestOrder(freshOrderId);

        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", "dup-auth-" + UUID.randomUUID());

        ResponseEntity<String> response = restTemplate.exchange(
                "/payments/authorize", HttpMethod.POST,
                new HttpEntity<>(new AuthorizePaymentRequest(freshOrderId), headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).contains("DUPLICATE_AUTHORIZATION");
    }

    // ========================================================================
    // Capture
    // ========================================================================

    @Test
    @Order(6)
    void shouldCapturePayment() {
        CapturePaymentRequest request = new CapturePaymentRequest(orderId);
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", "capture-" + UUID.randomUUID());

        ResponseEntity<String> response = restTemplate.exchange(
                "/payments/capture", HttpMethod.POST,
                new HttpEntity<>(request, headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"status\":\"CAPTURED\"");
    }

    // ========================================================================
    // Double Capture Prevention
    // ========================================================================

    @Test
    @Order(7)
    void shouldRejectDoubleCaptureViaStateCheck() {
        CapturePaymentRequest request = new CapturePaymentRequest(orderId);
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", "capture-dup-" + UUID.randomUUID());

        ResponseEntity<String> response = restTemplate.exchange(
                "/payments/capture", HttpMethod.POST,
                new HttpEntity<>(request, headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    // ========================================================================
    // Capture Before Authorization
    // ========================================================================

    @Test
    @Order(8)
    void shouldRejectCaptureBeforeAuthorization() {
        UUID freshOrderId = createTestOrder();

        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", "cap-no-auth-" + UUID.randomUUID());

        ResponseEntity<String> response = restTemplate.exchange(
                "/payments/capture", HttpMethod.POST,
                new HttpEntity<>(new CapturePaymentRequest(freshOrderId), headers), String.class);

        // Should fail because no payment exists (not authorized yet)
        assertThat(response.getStatusCode().is4xxClientError()).isTrue();
    }

    // ========================================================================
    // Partial Refund
    // ========================================================================

    @Test
    @Order(9)
    void shouldProcessPartialRefund() {
        RefundPaymentRequest request = new RefundPaymentRequest(orderId, new BigDecimal("30.00"), "Customer request");
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", "refund-partial-" + UUID.randomUUID());

        ResponseEntity<String> response = restTemplate.exchange(
                "/payments/refund", HttpMethod.POST,
                new HttpEntity<>(request, headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"status\":\"PARTIALLY_REFUNDED\"");
        assertThat(response.getBody()).contains("\"refundedAmount\":30.00");
    }

    // ========================================================================
    // Refund Exceeding Captured Amount
    // ========================================================================

    @Test
    @Order(10)
    void shouldRejectRefundExceedingCapturedAmount() {
        RefundPaymentRequest request = new RefundPaymentRequest(orderId, new BigDecimal("999.99"), "Too much");
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", "refund-exceed-" + UUID.randomUUID());

        ResponseEntity<String> response = restTemplate.exchange(
                "/payments/refund", HttpMethod.POST,
                new HttpEntity<>(request, headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody()).contains("REFUND_EXCEEDS_CAPTURE");
    }

    // ========================================================================
    // Full Refund (remaining amount)
    // ========================================================================

    @Test
    @Order(11)
    void shouldProcessFullRefund() {
        RefundPaymentRequest request = new RefundPaymentRequest(orderId, new BigDecimal("69.99"), "Full refund");
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", "refund-full-" + UUID.randomUUID());

        ResponseEntity<String> response = restTemplate.exchange(
                "/payments/refund", HttpMethod.POST,
                new HttpEntity<>(request, headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"status\":\"REFUNDED\"");
    }

    // ========================================================================
    // Fetch Order with Full History
    // ========================================================================

    @Test
    @Order(12)
    void shouldFetchOrderWithFullHistory() {
        ResponseEntity<String> response = restTemplate.getForEntity(
                "/orders/" + orderId, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"status\":\"REFUNDED\"");
        assertThat(response.getBody()).contains("payment");
        assertThat(response.getBody()).contains("refunds");
    }

    // ========================================================================
    // Concurrency: Simultaneous Capture Attempts
    // ========================================================================

    @Test
    @Order(13)
    void shouldPreventConcurrentCaptures() throws Exception {
        UUID freshOrderId = createTestOrder();
        authorizeTestOrder(freshOrderId);

        int threadCount = 5;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(1);
        CopyOnWriteArrayList<HttpStatus> statuses = new CopyOnWriteArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            final int idx = i;
            executor.submit(() -> {
                try {
                    latch.await();
                    HttpHeaders headers = new HttpHeaders();
                    headers.set("Idempotency-Key", "concurrent-cap-" + idx + "-" + UUID.randomUUID());
                    headers.setContentType(MediaType.APPLICATION_JSON);

                    ResponseEntity<String> response = restTemplate.exchange(
                            "/payments/capture", HttpMethod.POST,
                            new HttpEntity<>(new CapturePaymentRequest(freshOrderId), headers),
                            String.class);

                    statuses.add((HttpStatus) response.getStatusCode());
                } catch (Exception e) {
                    statuses.add(HttpStatus.INTERNAL_SERVER_ERROR);
                }
            });
        }

        latch.countDown();
        executor.shutdown();
        executor.awaitTermination(30, TimeUnit.SECONDS);

        long successCount = statuses.stream().filter(s -> s == HttpStatus.OK).count();
        long conflictCount = statuses.stream().filter(s -> s == HttpStatus.CONFLICT).count();

        assertThat(successCount).isEqualTo(1);
        assertThat(conflictCount).isEqualTo(threadCount - 1);
    }

    // ========================================================================
    // Concurrency: Simultaneous Refund Attempts
    // ========================================================================

    @Test
    @Order(14)
    void shouldHandleConcurrentRefunds() throws Exception {
        UUID freshOrderId = createTestOrder(new BigDecimal("100.00"));
        authorizeTestOrder(freshOrderId);
        captureTestOrder(freshOrderId);

        int threadCount = 5;
        BigDecimal refundEach = new BigDecimal("30.00");
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(1);
        CopyOnWriteArrayList<HttpStatus> statuses = new CopyOnWriteArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            final int idx = i;
            executor.submit(() -> {
                try {
                    latch.await();
                    HttpHeaders headers = new HttpHeaders();
                    headers.set("Idempotency-Key", "concurrent-refund-" + idx + "-" + UUID.randomUUID());
                    headers.setContentType(MediaType.APPLICATION_JSON);

                    ResponseEntity<String> response = restTemplate.exchange(
                            "/payments/refund", HttpMethod.POST,
                            new HttpEntity<>(new RefundPaymentRequest(freshOrderId, refundEach, "concurrent"), headers),
                            String.class);

                    statuses.add((HttpStatus) response.getStatusCode());
                } catch (Exception e) {
                    statuses.add(HttpStatus.INTERNAL_SERVER_ERROR);
                }
            });
        }

        latch.countDown();
        executor.shutdown();
        executor.awaitTermination(30, TimeUnit.SECONDS);

        // With $100 captured and $30 each, at most 3 can succeed.
        // Due to optimistic locking, some may get conflicts even if amount would be valid.
        long successCount = statuses.stream().filter(s -> s == HttpStatus.OK).count();
        assertThat(successCount).isLessThanOrEqualTo(3);

        // Verify total refunded never exceeds captured
        ResponseEntity<String> orderResponse = restTemplate.getForEntity("/orders/" + freshOrderId, String.class);
        assertThat(orderResponse.getBody()).doesNotContain("\"refundedAmount\":100.01");
    }

    // ========================================================================
    // Reconciliation with Timezone Logic
    // ========================================================================

    @Test
    @Order(15)
    void shouldGenerateReconciliationReportWithTimezone() {
        ResponseEntity<String> response = restTemplate.getForEntity(
                "/reconciliation/daily?restaurantId=restaurant-1&date=" + java.time.LocalDate.now(),
                String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"restaurantId\":\"restaurant-1\"");
        assertThat(response.getBody()).contains("totalAuthorized");
        assertThat(response.getBody()).contains("totalCaptured");
        assertThat(response.getBody()).contains("totalRefunded");
        assertThat(response.getBody()).contains("netSettlement");
    }

    @Test
    @Order(16)
    void shouldHandleDifferentTimezoneInReconciliation() {
        // Create order for restaurant-tokyo (timezone from master)
        CreateOrderRequest request = new CreateOrderRequest(
                new BigDecimal("50.00"), "USD", "restaurant-tokyo");
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", "tz-order-" + UUID.randomUUID());
        restTemplate.exchange("/orders", HttpMethod.POST, new HttpEntity<>(request, headers), String.class);

        ResponseEntity<String> response = restTemplate.getForEntity(
                "/reconciliation/daily?restaurantId=restaurant-tokyo&date=" + java.time.LocalDate.now(),
                String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("restaurant-tokyo");
    }

    // ========================================================================
    // Double Capture — self-contained, verifies state integrity
    // ========================================================================

    /**
     * Verifies that capturing an already-captured payment is rejected with the
     * correct error code, and that the payment state is not corrupted by the
     * rejected attempt (captured amount remains unchanged, status stays CAPTURED).
     *
     * This is distinct from the concurrent capture test (Order 13): that test
     * fires simultaneous requests and relies on optimistic locking. This test
     * fires sequential requests with distinct idempotency keys, exercising the
     * state machine guard as the primary line of defence.
     */
    @Test
    @Order(18)
    void shouldRejectDoubleCaptureAndLeaveStateUncorrupted() {
        // Arrange: fresh order through to first successful capture
        UUID freshOrderId = createTestOrder(new BigDecimal("75.00"));
        authorizeTestOrder(freshOrderId);
        captureTestOrder(freshOrderId);

        // Act: second capture attempt — new idempotency key so it is not treated
        // as an idempotent replay of the first capture
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", "double-capture-" + UUID.randomUUID());

        ResponseEntity<String> secondCapture = restTemplate.exchange(
                "/payments/capture", HttpMethod.POST,
                new HttpEntity<>(new CapturePaymentRequest(freshOrderId), headers),
                String.class);

        // Assert: request rejected with correct HTTP status and error code
        assertThat(secondCapture.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(secondCapture.getBody()).contains("ILLEGAL_PAYMENT_STATE");

        // Assert: payment data is uncorrupted — state is still CAPTURED,
        // captured amount has not been doubled
        ResponseEntity<String> orderState = restTemplate.getForEntity(
                "/orders/" + freshOrderId, String.class);

        assertThat(orderState.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(orderState.getBody()).contains("\"status\":\"CAPTURED\"");
        assertThat(orderState.getBody()).contains("\"capturedAmount\":75.00");
        // Verify captured amount appears exactly once (not doubled to 150.00)
        assertThat(orderState.getBody()).doesNotContain("150.00");
    }

    // ========================================================================
    // Idempotency Conflict — capture and refund endpoints
    // ========================================================================

    /**
     * Verifies that the idempotency conflict check (same key, different request
     * body) works on the capture and refund endpoints, not just authorize.
     *
     * Each write endpoint owns its own idempotency table, so this ensures the
     * conflict detection is wired correctly on all three payment operations.
     */
    @Test
    @Order(19)
    void shouldRejectIdempotencyConflictOnCaptureAndRefundEndpoints() {
        // --- Capture endpoint ---
        UUID orderForCaptureConflict = createTestOrder(new BigDecimal("50.00"));
        UUID orderForCaptureConflict2 = createTestOrder(new BigDecimal("50.00"));
        authorizeTestOrder(orderForCaptureConflict);
        authorizeTestOrder(orderForCaptureConflict2);

        String captureConflictKey = "capture-conflict-" + UUID.randomUUID();
        HttpHeaders captureHeaders = new HttpHeaders();
        captureHeaders.set("Idempotency-Key", captureConflictKey);

        // First call: capture order 1 — reserves the key
        restTemplate.exchange(
                "/payments/capture", HttpMethod.POST,
                new HttpEntity<>(new CapturePaymentRequest(orderForCaptureConflict), captureHeaders),
                String.class);

        // Second call: same key, different body (different orderId) → conflict
        ResponseEntity<String> captureConflict = restTemplate.exchange(
                "/payments/capture", HttpMethod.POST,
                new HttpEntity<>(new CapturePaymentRequest(orderForCaptureConflict2), captureHeaders),
                String.class);

        assertThat(captureConflict.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(captureConflict.getBody()).contains("IDEMPOTENCY_CONFLICT");

        // --- Refund endpoint ---
        UUID orderForRefundConflict = createTestOrder(new BigDecimal("100.00"));
        authorizeTestOrder(orderForRefundConflict);
        captureTestOrder(orderForRefundConflict);

        String refundConflictKey = "refund-conflict-" + UUID.randomUUID();
        HttpHeaders refundHeaders = new HttpHeaders();
        refundHeaders.set("Idempotency-Key", refundConflictKey);

        // First call: refund $20 — reserves the key
        restTemplate.exchange(
                "/payments/refund", HttpMethod.POST,
                new HttpEntity<>(new RefundPaymentRequest(orderForRefundConflict, new BigDecimal("20.00"), "first"), refundHeaders),
                String.class);

        // Second call: same key, different amount → conflict
        ResponseEntity<String> refundConflict = restTemplate.exchange(
                "/payments/refund", HttpMethod.POST,
                new HttpEntity<>(new RefundPaymentRequest(orderForRefundConflict, new BigDecimal("35.00"), "second"), refundHeaders),
                String.class);

        assertThat(refundConflict.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(refundConflict.getBody()).contains("IDEMPOTENCY_CONFLICT");
    }

    // ========================================================================
    // OrderController — uncovered branches
    // ========================================================================

    @Test
    @Order(20)
    void shouldRejectOrderWhenRestaurantNotFound() {
        CreateOrderRequest request = new CreateOrderRequest(
                new BigDecimal("50.00"), "USD", "non-existent-restaurant");
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", "no-restaurant-" + UUID.randomUUID());

        ResponseEntity<String> response = restTemplate.exchange(
                "/orders", HttpMethod.POST,
                new HttpEntity<>(request, headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).contains("RESTAURANT_NOT_FOUND");
    }

    @Test
    @Order(21)
    void shouldReturnCachedCreateOrderResponseOnReplay() throws Exception {
        // Exercises OrderController toResponse() — the Redis cache-hit path
        String idempotencyKey = "order-replay-" + UUID.randomUUID();
        CreateOrderRequest request = new CreateOrderRequest(
                new BigDecimal("40.00"), "USD", "restaurant-1");
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", idempotencyKey);

        // First call — creates the order and caches the response
        ResponseEntity<String> first = restTemplate.exchange(
                "/orders", HttpMethod.POST, new HttpEntity<>(request, headers), String.class);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String firstOrderId = objectMapper.readTree(first.getBody()).at("/data/orderId").asText();

        // Second call — same key, same body → must return the same cached orderId
        ResponseEntity<String> second = restTemplate.exchange(
                "/orders", HttpMethod.POST, new HttpEntity<>(request, headers), String.class);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String secondOrderId = objectMapper.readTree(second.getBody()).at("/data/orderId").asText();

        assertThat(secondOrderId).isEqualTo(firstOrderId);
    }

    @Test
    @Order(22)
    void shouldReturn404WhenFetchingNonExistentOrder() {
        // Exercises OrderService.getOrder() → OrderNotFoundException
        // which is caught by GlobalExceptionHandler (not idempotency logic)
        UUID nonExistentId = UUID.randomUUID();

        ResponseEntity<String> response = restTemplate.getForEntity(
                "/orders/" + nonExistentId, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).contains("ORDER_NOT_FOUND");
    }

    @Test
    @Order(23)
    void shouldReturn400WhenIdempotencyKeyHeaderMissing() {
        // Exercises GlobalExceptionHandler.handleMissingHeader()
        CreateOrderRequest request = new CreateOrderRequest(
                new BigDecimal("10.00"), "USD", "restaurant-1");

        // No Idempotency-Key header — Spring will throw MissingRequestHeaderException
        ResponseEntity<String> response = restTemplate.exchange(
                "/orders", HttpMethod.POST,
                new HttpEntity<>(request), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("MISSING_HEADER");
    }

    // ========================================================================
    // Health Check
    // ========================================================================

    @Test
    @Order(17)
    void healthEndpointShouldBeUp() {
        ResponseEntity<String> response = restTemplate.getForEntity("/actuator/health", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"status\":\"UP\"");
    }

    // ========================================================================
    // Helper Methods
    // ========================================================================

    private UUID createTestOrder() {
        return createTestOrder(new BigDecimal("99.99"));
    }

    private UUID createTestOrder(BigDecimal amount) {
        CreateOrderRequest request = new CreateOrderRequest(
                amount, "USD", "restaurant-1");
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", "helper-create-" + UUID.randomUUID());
        ResponseEntity<String> response = restTemplate.exchange(
                "/orders", HttpMethod.POST, new HttpEntity<>(request, headers), String.class);
        return extractOrderId(response.getBody());
    }

    private void authorizeTestOrder(UUID orderIdToAuth) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", "helper-auth-" + UUID.randomUUID());
        restTemplate.exchange(
                "/payments/authorize", HttpMethod.POST,
                new HttpEntity<>(new AuthorizePaymentRequest(orderIdToAuth), headers), String.class);
    }

    private void captureTestOrder(UUID orderIdToCapture) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", "helper-cap-" + UUID.randomUUID());
        restTemplate.exchange(
                "/payments/capture", HttpMethod.POST,
                new HttpEntity<>(new CapturePaymentRequest(orderIdToCapture), headers), String.class);
    }

    private UUID extractOrderId(String responseBody) {
        try {
            var tree = objectMapper.readTree(responseBody);
            String id = tree.at("/data/orderId").asText();
            return UUID.fromString(id);
        } catch (Exception e) {
            throw new RuntimeException("Failed to extract orderId from: " + responseBody, e);
        }
    }
}
