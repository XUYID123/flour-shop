package com.dong.flourshop.common;

import com.dong.flourshop.common.auth.AuthIdentity;
import com.dong.flourshop.common.checkout.CartDeduction;
import com.dong.flourshop.common.checkout.PurchaseItems;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.LogValues;
import com.dong.flourshop.common.logging.ResultCodeContext;
import com.dong.flourshop.common.result.GlobalExceptionHandler;
import com.dong.flourshop.common.result.Result;
import com.dong.flourshop.common.trace.MdcTaskDecorator;
import com.dong.flourshop.common.trace.TraceContext;
import com.dong.flourshop.common.trace.TraceServletFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommonCoreTests {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void resultAndExceptionCarryTraceAndBusinessCode() {
        try (var ignored = TraceContext.open("trace-abc-123")) {
            Result<String> ok = Result.success("flour");
            assertThat(ok.getCode()).isEqualTo("OK");
            assertThat(ok.getData()).isEqualTo("flour");
            assertThat(ok.getTraceId()).isEqualTo("trace-abc-123");

            var handler = new GlobalExceptionHandler();
            var rateResp = handler.handleBusinessException(new BusinessException(ErrorCode.RATE_LIMITED));
            assertThat(rateResp.getStatusCode().value()).isEqualTo(429);
            assertThat(rateResp.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
            assertThat(rateResp.getBody().getCode()).isEqualTo("RATE_LIMITED");

            var errResp = handler.handleUnknownException(new RuntimeException("secret sql details"));
            assertThat(errResp.getStatusCode().value()).isEqualTo(500);
            assertThat(errResp.getBody().getCode()).isEqualTo("INTERNAL_ERROR");
            assertThat(errResp.getBody().getMessage()).doesNotContain("secret sql");
        }
        assertThat(MDC.get(TraceContext.MDC_KEY)).isNull();
    }

    @Test
    void traceFilterReusesValidHeaderAndCleansMdc() throws Exception {
        var filter = new TraceServletFilter();
        var request = new MockHttpServletRequest("GET", "/api/v1/products");
        request.addHeader(TraceContext.HEADER, "valid-trace-01");
        var response = new MockHttpServletResponse();
        var seenInChain = new AtomicReference<String>();

        filter.doFilter(request, response, (req, res) -> seenInChain.set(MDC.get(TraceContext.MDC_KEY)));

        assertThat(seenInChain.get()).isEqualTo("valid-trace-01");
        assertThat(response.getHeader(TraceContext.HEADER)).isEqualTo("valid-trace-01");
        assertThat(response.getHeader(TraceContext.LEGACY_HEADER)).isEqualTo("valid-trace-01");
        assertThat(MDC.get(TraceContext.MDC_KEY)).isNull();
    }

    @Test
    void traceFilterRegeneratesOnInvalidOrAmbiguousHeaders() throws Exception {
        var filter = new TraceServletFilter();
        var request = new MockHttpServletRequest("GET", "/api/v1/products");
        request.addHeader(TraceContext.HEADER, "bad\r\ninjection");
        var response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        String generated = response.getHeader(TraceContext.HEADER);
        assertThat(TraceContext.isValid(generated)).isTrue();
        assertThat(generated).isNotEqualTo("bad\r\ninjection");
    }

    @Test
    void mdcTaskDecoratorPropagatesAndRestoresContext() {
        MDC.put(TraceContext.MDC_KEY, "parent-trace");
        var decorator = new MdcTaskDecorator();
        var observed = new AtomicReference<String>();
        Runnable decorated = decorator.decorate(() -> observed.set(MDC.get(TraceContext.MDC_KEY)));

        MDC.put(TraceContext.MDC_KEY, "worker-original");
        decorated.run();

        assertThat(observed.get()).isEqualTo("parent-trace");
        assertThat(MDC.get(TraceContext.MDC_KEY)).isEqualTo("worker-original");
    }

    @Test
    void logValuesAndResultCodeContextSanitizeInput() {
        assertThat(LogValues.safe("line1\nline2\tval")).isEqualTo("line1_line2_val");
        assertThat(LogValues.safe(new Object())).isEqualTo("-");
        assertThat(ResultCodeContext.code("ORDER_CREATED")).isEqualTo("ORDER_CREATED");
        assertThat(ResultCodeContext.code("bad code\n")).isEqualTo("-");
    }

    @Test
    void authIdentityRequiresRequestAttribute() {
        var req = new MockHttpServletRequest();
        assertThatThrownBy(() -> AuthIdentity.requireUserId(req))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("UNAUTHORIZED");

        req.setAttribute(AuthIdentity.REQUEST_ATTRIBUTE, new AuthIdentity(42L, "alice", Set.of("order:create")));
        assertThat(AuthIdentity.requireUserId(req)).isEqualTo(42L);
        assertThat(AuthIdentity.require(req).hasPermission("order:create")).isTrue();
    }

    @Test
    void purchaseItemsAndCartDeductionFingerprintAreCanonical() {
        UUID orderNo = UUID.randomUUID();
        var a = new CartDeduction(orderNo, "101", List.of(
                new PurchaseItems.Item("20", 2),
                new PurchaseItems.Item("10", 1)));
        var b = new CartDeduction(orderNo, "101", List.of(
                new PurchaseItems.Item("10", 1),
                new PurchaseItems.Item("20", 2)));
        assertThat(a.fingerprint()).isEqualTo(b.fingerprint());

        assertThatThrownBy(() -> PurchaseItems.validated(List.of(
                new PurchaseItems.Item("10", 1),
                new PurchaseItems.Item("10", 2))))
                .isInstanceOf(BusinessException.class);
    }
}
