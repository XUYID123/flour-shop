package com.dong.flourshop.common.logging;

/**
 * 请求级业务结果码属性约定，仅允许安全的大写编码进入访问日志。
 */
public final class ResultCodeContext {
    public static final String ATTRIBUTE = ResultCodeContext.class.getName() + ".code";

    private ResultCodeContext() { }

    public static String code(Object value) {
        return value instanceof String text && text.matches("[A-Z][A-Z0-9_]{0,63}") ? text : "-";
    }
}
