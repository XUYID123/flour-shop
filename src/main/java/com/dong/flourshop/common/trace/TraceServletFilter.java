package com.dong.flourshop.common.trace;

import com.dong.flourshop.common.logging.ServletAccessLog;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashSet;

/**
 * 最高优先级 Servlet 请求入口：统一绑定/清理 X-Trace-Id 与 MDC，并记录访问摘要日志。
 */
public class TraceServletFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(TraceServletFilter.class);

    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String traceId = (String) request.getAttribute(TraceContext.REQUEST_ATTRIBUTE);
        if (traceId == null) {
            traceId = TraceContext.singleValid(Collections.list(request.getHeaders(TraceContext.HEADER)));
            if (traceId == null && request.getHeader(TraceContext.HEADER) == null) {
                traceId = TraceContext.singleValid(Collections.list(request.getHeaders(TraceContext.LEGACY_HEADER)));
            }
            if (traceId == null) {
                traceId = TraceContext.newId();
            }
            request.setAttribute(TraceContext.REQUEST_ATTRIBUTE, traceId);
        }
        MDC.clear();
        MDC.put(TraceContext.MDC_KEY, traceId);
        setResponseHeaders(response, traceId);
        var access = ServletAccessLog.start(request, response);
        try {
            log.debug("Servlet request entered; method={}, dispatcher={}", request.getMethod(), request.getDispatcherType());
            chain.doFilter(withHeaders(request, traceId), response);
        } catch (IOException | ServletException | RuntimeException | Error failure) {
            access.failed();
            throw failure;
        } finally {
            access.returned();
            MDC.clear();
        }
    }

    @Override
    protected void doFilterNestedErrorDispatch(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        chain.doFilter(withHeaders(request, (String) request.getAttribute(TraceContext.REQUEST_ATTRIBUTE)), response);
    }

    private static void setResponseHeaders(HttpServletResponse response, String id) {
        response.setHeader(TraceContext.HEADER, id);
        response.setHeader(TraceContext.LEGACY_HEADER, id);
    }

    private static HttpServletRequest withHeaders(HttpServletRequest request, String id) {
        return new HttpServletRequestWrapper(request) {
            private boolean isTrace(String name) {
                return TraceContext.HEADER.equalsIgnoreCase(name) || TraceContext.LEGACY_HEADER.equalsIgnoreCase(name);
            }

            @Override
            public String getHeader(String name) {
                return isTrace(name) ? id : super.getHeader(name);
            }

            @Override
            public Enumeration<String> getHeaders(String name) {
                return isTrace(name) ? Collections.enumeration(Collections.singletonList(id)) : super.getHeaders(name);
            }

            @Override
            public Enumeration<String> getHeaderNames() {
                var names = new LinkedHashSet<>(Collections.list(super.getHeaderNames()));
                names.removeIf(this::isTrace);
                names.add(TraceContext.HEADER);
                names.add(TraceContext.LEGACY_HEADER);
                return Collections.enumeration(names);
            }
        };
    }
}
