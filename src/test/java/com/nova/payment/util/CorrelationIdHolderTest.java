package com.nova.payment.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CorrelationIdHolderTest {

    @AfterEach
    void cleanup() {
        CorrelationIdHolder.clear();
    }

    @Test
    void shouldReturnSetValue() {
        CorrelationIdHolder.set("test-correlation-123");
        assertThat(CorrelationIdHolder.get()).isEqualTo("test-correlation-123");
    }

    @Test
    void shouldReturnRandomUUIDWhenNotSet() {
        // No value set — should fall back to a generated UUID
        String id = CorrelationIdHolder.get();
        assertThat(id).isNotNull().isNotBlank();
        // Validate it looks like a UUID
        assertThat(id).matches("[0-9a-f\\-]{36}");
    }

    @Test
    void shouldReturnNullAfterClear() {
        CorrelationIdHolder.set("some-id");
        CorrelationIdHolder.clear();
        // After clear, get() should return a new random UUID (not the old value)
        String id = CorrelationIdHolder.get();
        assertThat(id).isNotEqualTo("some-id");
    }

    @Test
    void shouldBeIsolatedPerThread() throws InterruptedException {
        CorrelationIdHolder.set("main-thread-id");

        String[] threadValue = new String[1];
        Thread other = new Thread(() -> {
            // Other thread sees no value → gets a random UUID
            threadValue[0] = CorrelationIdHolder.get();
        });
        other.start();
        other.join();

        assertThat(threadValue[0]).isNotEqualTo("main-thread-id");
        assertThat(CorrelationIdHolder.get()).isEqualTo("main-thread-id");
    }
}
