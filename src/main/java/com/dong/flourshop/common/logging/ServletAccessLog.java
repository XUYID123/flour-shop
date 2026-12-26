package com.dong.flourshop.common.logging;

import com.dong.flourshop.common.auth.AuthIdentity;
import com.dong.flourshop.common.trace.TraceContext;
import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 每次逻辑请求输出一条结构化 HTTP_ACCESS 日志，不打印认证头、查询串或请求体。
 */
public final class ServletAccessLog implements AsyncListener {
    private static final Logger log = LoggerFactory.getLogger(ServletAccessLog.class);
    private static final String ATTRIBUTE = ServletAccessLog.class.getName();

    private final long start = System.nanoTime();
    private final AtomicBoolean written = new AtomicBoolean();
    private final HttpServletRequest request;
    private final HttpServletResponse response;
    private volatile boolean failed;

    private ServletAccessLog(HttpServletRequest request, HttpServletResponse response) {
        this.request = request;
        this.response = response;
    }

    public static ServletAccessLog start(HttpServletRequest request, HttpServletResponse response) {
        if (request.getAttribute(ATTRIBUTE) instanceof ServletAccessLog existing) {
            return existing;
        }
        var state = new ServletAccessLog(request, response);
        request.setAttribute(ATTRIBUTE, state);
        return state;
    }

    public void failed() {
        failed = true;
    }

    public void returned() {
        if (request.isAsyncStarted()) {
            try {
                request.getAsyncContext().addListener(this);
                return;
            } catch (IllegalStateException completed) {
                // Async already completed; fall through to emit once.
            }
        }
        finish();
    }

    private void finish() {
        if (!written.compareAndSet(false, true)) {
            return;
        }
        String trace = (String) request.getAttribute(TraceContext.REQUEST_ATTRIBUTE);
        if (TraceContext.isValid(trace)) {
            try (var ignored = TraceContext.open(trace)) {
                write();
            }
        } else {
            write();
        }
    }

    private void write() {
        String user = AuthIdentity.current(request).map(id -> LogValues.safe(id.userId())).orElse("-");
        int status = failed && response.getStatus() < 400 ? 500 : response.getStatus();
        String code = ResultCodeContext.code(request.getAttribute(ResultCodeContext.ATTRIBUTE));
        if ("-".equals(code)) {
            code = failed ? "INTERNAL_ERROR" : "HTTP_" + status;
        }
        log.info("event=HTTP_ACCESS method={} path={} status={} code={} userId={} durationMs={} outcome={}",
                LogValues.safe(request.getMethod()),
                LogValues.safe(request.getRequestURI()),
                status,
                code,
                user,
                (System.nanoTime() - start) / 1_000_000,
                failed ? "ERROR" : "COMPLETE");
    }

    @Override
    public void onComplete(AsyncEvent event) { finish(); }

    @Override
    public void onTimeout(AsyncEvent event) { failed = true; }

    @Override
    public void onError(AsyncEvent event) { failed = true; }

    @Override
    public void onStartAsync(AsyncEvent event) { event.getAsyncContext().addListener(this); }
}
