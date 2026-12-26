package com.dong.flourshop.infrastructure.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ClientIpAndAntiAbuseTests {

    @Test
    void clientIpResolverIgnoresUntrustedForwardedForAndWalksTrustedChain() {
        var directResolver = new ClientIpResolver(List.of());
        var req1 = new MockHttpServletRequest();
        req1.setRemoteAddr("198.51.100.10");
        req1.addHeader("X-Forwarded-For", "203.0.113.5");
        assertThat(directResolver.resolve(req1)).isEqualTo("198.51.100.10");

        var proxyResolver = new ClientIpResolver(List.of("10.0.0.0/8", "172.16.0.1"));
        var req2 = new MockHttpServletRequest();
        req2.setRemoteAddr("10.1.2.3");
        req2.addHeader("X-Forwarded-For", "1.1.1.1, 203.0.113.9, 172.16.0.1");
        assertThat(proxyResolver.resolve(req2)).isEqualTo("203.0.113.9");

        var badReq = new MockHttpServletRequest();
        badReq.setRemoteAddr("10.1.2.3");
        badReq.addHeader("X-Forwarded-For", "not-an-ip");
        assertThat(proxyResolver.resolve(badReq)).isEqualTo("10.1.2.3");
    }

    @SuppressWarnings("unchecked")
    @Test
    void antiAbuseFilterAppliesAllAndSpecializedPoliciesAndFailsClosed() throws Exception {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        var config = new SecurityProperties.AntiAbuse(
                true, 120, Duration.ofSeconds(60), 3, Duration.ofMinutes(5),
                "flour:abuse:v1", List.of(),
                Map.of("login", new SecurityProperties.PolicyRule(10, 20, Set.of("POST"), List.of("/api/auth/login"))));
        var limiter = new RedisAbuseLimiter(redis, config);
        var filter = new AntiAbuseFilter(new ClientIpResolver(List.of()), limiter, new ObjectMapper(), config);

        assertThat(filter.resolvePlan("POST", "/api/auth/login"))
                .extracting(AntiAbuseFilter.AbusePolicy::name)
                .containsExactly("all", "login");

        // 1. Rate limited on second policy -> 429 + Retry-After
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenReturn(List.of(1L, 0L, 0L, 1L))
                .thenReturn(List.of(0L, 12500L, 0L, 10L));

        var req = new MockHttpServletRequest("POST", "/api/auth/login");
        req.setRemoteAddr("203.0.113.7");
        var res = new MockHttpServletResponse();
        filter.doFilter(req, res, new MockFilterChain());

        assertThat(res.getStatus()).isEqualTo(429);
        assertThat(res.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("13");
        assertThat(res.getContentAsString()).contains("RATE_LIMITED");

        // 2. Redis failure -> 503 fail-closed
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenThrow(new QueryTimeoutException("redis unavailable"));
        var errRes = new MockHttpServletResponse();
        filter.doFilter(req, errRes, new MockFilterChain());
        assertThat(errRes.getStatus()).isEqualTo(503);
        assertThat(errRes.getContentAsString()).contains("DEPENDENCY_UNAVAILABLE");
    }
}
