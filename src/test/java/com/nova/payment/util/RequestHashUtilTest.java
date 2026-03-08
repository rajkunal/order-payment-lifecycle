package com.nova.payment.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RequestHashUtilTest {

    @Test
    void shouldProduceDeterministicHash() {
        String hash1 = RequestHashUtil.hash("test body");
        String hash2 = RequestHashUtil.hash("test body");
        assertThat(hash1).isEqualTo(hash2);
    }

    @Test
    void shouldProduceDifferentHashForDifferentInput() {
        String hash1 = RequestHashUtil.hash("body A");
        String hash2 = RequestHashUtil.hash("body B");
        assertThat(hash1).isNotEqualTo(hash2);
    }

    @Test
    void shouldProduce64CharHexString() {
        String hash = RequestHashUtil.hash("some input");
        assertThat(hash).hasSize(64);
        assertThat(hash).matches("[0-9a-f]+");
    }
}
