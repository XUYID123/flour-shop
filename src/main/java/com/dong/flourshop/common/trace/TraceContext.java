package com.dong.flourshop.common.trace;

import org.slf4j.MDC;

import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;

/**
 * 全站唯一追踪 ID 约定（HTTP 头 + MDC）；仅用于日志关联，禁止用作身份或幂等凭据。
 */
public final class TraceContext {
    public static final String HEADER = "X-Trace-Id";
    public static final String LEGACY_HEADER = "X-Request-Id";
    public static final String MDC_KEY = "traceId";
    public static final String REQUEST_ATTRIBUTE = TraceContext.class.getName() + ".id";
    private static final SecureRandom RANDOM = new SecureRandom();

    private TraceContext() { }

    public static String newId() {
        byte[] bytes = new byte[8];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    public static boolean isValid(String value) {
        return value != null && value.matches("[A-Za-z0-9._-]{1,64}");
    }

    public static String singleValid(List<String> values) {
        return values != null && values.size() == 1 && isValid(values.get(0)) ? values.get(0) : null;
    }

    public static String currentOrNull() {
        return MDC.get(MDC_KEY);
    }

    public static Scope open(String traceId) {
        if (!isValid(traceId)) {
            throw new IllegalArgumentException("Invalid trace ID");
        }
        String previous = MDC.get(MDC_KEY);
        MDC.put(MDC_KEY, traceId);
        return () -> {
            MDC.remove(MDC_KEY);
            if (previous != null) {
                MDC.put(MDC_KEY, previous);
            }
        };
    }

    @FunctionalInterface
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }
}
