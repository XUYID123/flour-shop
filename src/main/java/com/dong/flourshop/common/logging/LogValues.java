package com.dong.flourshop.common.logging;

/**
 * 日志字段脱敏工具：仅接受标量，截断长度并清洗控制/空白字符，防止日志注入与敏感 DTO 泄露。
 */
public final class LogValues {
    private LogValues() { }

    public static String safe(Object value) {
        if (!(value instanceof CharSequence || value instanceof Number || value instanceof Boolean || value instanceof Enum<?>)) {
            return "-";
        }
        String text = value.toString();
        return text.substring(0, Math.min(text.length(), 256)).replaceAll("[\\p{Cntrl}\\s]", "_");
    }
}
