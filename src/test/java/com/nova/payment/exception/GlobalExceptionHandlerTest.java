package com.nova.payment.exception;

import com.nova.payment.dto.ApiResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Unit test for GlobalExceptionHandler using standaloneSetup.
 * standaloneSetup explicitly registers both the controller and the advice,
 * avoiding the auto-discovery issues of @WebMvcTest with inner controllers.
 */
class GlobalExceptionHandlerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new TestController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    // Minimal controller that throws each exception type on demand
    @RestController
    @RequestMapping("/test-exceptions")
    static class TestController {
        @GetMapping("/order-not-found")
        public void orderNotFound() { throw new OrderNotFoundException(UUID.randomUUID()); }

        @GetMapping("/payment-not-found")
        public void paymentNotFound() { throw new PaymentNotFoundException(UUID.randomUUID()); }

        @GetMapping("/restaurant-not-found")
        public void restaurantNotFound() { throw new RestaurantNotFoundException("unknown-restaurant"); }

        @GetMapping("/duplicate-auth")
        public void duplicateAuth() { throw new DuplicateAuthorizationException(UUID.randomUUID()); }

        @GetMapping("/illegal-payment-state")
        public void illegalPaymentState() { throw new IllegalPaymentStateException("bad state"); }

        @GetMapping("/refund-exceeds")
        public void refundExceeds() {
            throw new RefundExceedsCaptureException(
                    new java.math.BigDecimal("100"), new java.math.BigDecimal("50"));
        }

        @GetMapping("/idempotency-conflict")
        public void idempotencyConflict() { throw new IdempotencyConflictException("key-123"); }

        @GetMapping("/concurrent-modification")
        public void concurrentModification() {
            throw new ConcurrentModificationException("concurrent");
        }

        @GetMapping("/illegal-state")
        public void illegalState() { throw new IllegalStateException("illegal"); }

        @GetMapping("/generic-error")
        public void genericError() { throw new RuntimeException("unexpected"); }

        @PostMapping(value = "/validation", consumes = MediaType.APPLICATION_JSON_VALUE)
        public void validation(@RequestBody @jakarta.validation.Valid ValidatedBody body) {}

        record ValidatedBody(@jakarta.validation.constraints.NotBlank String name) {}
    }

    @Test
    void shouldReturn404ForOrderNotFound() throws Exception {
        mockMvc.perform(get("/test-exceptions/order-not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("ORDER_NOT_FOUND"));
    }

    @Test
    void shouldReturn404ForPaymentNotFound() throws Exception {
        mockMvc.perform(get("/test-exceptions/payment-not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("PAYMENT_NOT_FOUND"));
    }

    @Test
    void shouldReturn404ForRestaurantNotFound() throws Exception {
        mockMvc.perform(get("/test-exceptions/restaurant-not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("RESTAURANT_NOT_FOUND"));
    }

    @Test
    void shouldReturn409ForDuplicateAuthorization() throws Exception {
        mockMvc.perform(get("/test-exceptions/duplicate-auth"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("DUPLICATE_AUTHORIZATION"));
    }

    @Test
    void shouldReturn409ForIllegalPaymentState() throws Exception {
        mockMvc.perform(get("/test-exceptions/illegal-payment-state"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ILLEGAL_PAYMENT_STATE"));
    }

    @Test
    void shouldReturn422ForRefundExceedsCapture() throws Exception {
        mockMvc.perform(get("/test-exceptions/refund-exceeds"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("REFUND_EXCEEDS_CAPTURE"));
    }

    @Test
    void shouldReturn422ForIdempotencyConflict() throws Exception {
        mockMvc.perform(get("/test-exceptions/idempotency-conflict"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_CONFLICT"));
    }

    @Test
    void shouldReturn409ForConcurrentModification() throws Exception {
        mockMvc.perform(get("/test-exceptions/concurrent-modification"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CONCURRENT_MODIFICATION"));
    }

    @Test
    void shouldReturn409ForIllegalState() throws Exception {
        mockMvc.perform(get("/test-exceptions/illegal-state"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ILLEGAL_STATE"));
    }

    @Test
    void shouldReturn500ForUnexpectedError() throws Exception {
        mockMvc.perform(get("/test-exceptions/generic-error"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error.code").value("INTERNAL_ERROR"));
    }

    @Test
    void shouldReturn400ForValidationError() throws Exception {
        mockMvc.perform(post("/test-exceptions/validation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }
}
