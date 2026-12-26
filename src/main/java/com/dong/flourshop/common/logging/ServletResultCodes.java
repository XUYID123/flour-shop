package com.dong.flourshop.common.logging;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 统一记录当前 Servlet 请求的业务结果码。
 */
public final class ServletResultCodes {
    private ServletResultCodes() { }

    public static void record(HttpServletRequest request, String code) {
        request.setAttribute(ResultCodeContext.ATTRIBUTE, ResultCodeContext.code(code));
    }

    public static void record(String code) {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            record(attrs.getRequest(), code);
        }
    }
}
