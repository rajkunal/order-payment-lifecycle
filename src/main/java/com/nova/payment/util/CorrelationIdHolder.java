package com.nova.payment.util;

import java.util.UUID;

/**
 * Thread-local holder for request correlation IDs.
 * Set by the CorrelationIdFilter at request entry, cleared on exit.
 */
public final class CorrelationIdHolder {

    private static final ThreadLocal<String> HOLDER = new ThreadLocal<>();

    private CorrelationIdHolder() {}

    public static void set(String correlationId) {
        HOLDER.set(correlationId);
    }

    public static String get() {
        String id = HOLDER.get();
        return id != null ? id : UUID.randomUUID().toString();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
