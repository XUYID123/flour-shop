package com.dong.flourshop.infrastructure.security;

import com.dong.flourshop.common.auth.AuthIdentity;
import com.dong.flourshop.common.auth.UserPermissionSnapshot;
import com.dong.flourshop.common.exception.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RbacPolicyAndFilterTests {

    @Test
    void evaluatorEnforcesDefaultDenyAndAllVsAnyRules() {
        var evaluator = new RbacPolicyEvaluator(
                List.of(new RbacModels.Endpoint(Set.of("GET"), List.of("/api/v1/products/**"))),
                List.of(
                        new RbacModels.Rule("order-create",
                                new RbacModels.Endpoint(Set.of("POST"), List.of("/api/v1/orders")),
                                Set.of("order:create"), RbacModels.Match.ALL),
                        new RbacModels.Rule("admin-any",
                                new RbacModels.Endpoint(Set.of("GET"), List.of("/api/v1/admin/**")),
                                Set.of("admin:read", "ops:read"), RbacModels.Match.ANY)));

        assertThat(evaluator.isWhitelisted("GET", "/api/v1/products/123/")).isTrue();
        assertThat(evaluator.isWhitelisted("POST", "/api/v1/orders")).isFalse();

        var buyer = new UserPermissionSnapshot("10", true, Set.of("order:create"));
        var disabled = new UserPermissionSnapshot("10", false, Set.of("order:create"));
        var ops = new UserPermissionSnapshot("11", true, Set.of("ops:read"));

        assertThat(evaluator.isAllowed(buyer, "POST", "/api/v1/orders/")).isTrue();
        assertThat(evaluator.isAllowed(disabled, "POST", "/api/v1/orders")).isFalse();
        assertThat(evaluator.isAllowed(buyer, "DELETE", "/api/v1/orders/1")).isFalse();
        assertThat(evaluator.isAllowed(ops, "GET", "/api/v1/admin/orders")).isTrue();
    }

    @SuppressWarnings("unchecked")
    @Test
    void permissionServiceCachesLoadsAndFailsClosedOnRedisError() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        AtomicInteger dbCalls = new AtomicInteger();

        var service = new RbacPermissionService(
                redis,
                userId -> {
                    dbCalls.incrementAndGet();
                    return new UserPermissionSnapshot(Long.toString(userId), true, Set.of("order:create"));
                },
                new ObjectMapper(),
                "flour:rbac:v1",
                Duration.ofSeconds(30));

        when(ops.get(anyString())).thenReturn(null);
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenReturn("epoch-1")
                .thenReturn(1L);

        UserPermissionSnapshot loaded = service.loadPermissions(55L);
        assertThat(loaded.permissions()).containsExactly("order:create");
        assertThat(dbCalls.get()).isEqualTo(1);

        when(ops.get(anyString())).thenThrow(new QueryTimeoutException("redis timeout"));
        assertThatThrownBy(() -> service.loadPermissions(55L))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("DEPENDENCY_UNAVAILABLE");
    }

    @Test
    void jwtRbacFilterEnforcesWhitelistAuthnAndAuthz() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        KeyPair pair = gen.generateKeyPair();
        var jwtProps = new SecurityProperties.Jwt("", "", "flour-shop-user", "flour-shop-api",
                Duration.ofMinutes(15), Duration.ofSeconds(30), 8192);
        var jwt = new JwtTokenService((RSAPrivateKey) pair.getPrivate(), (RSAPublicKey) pair.getPublic(),
                jwtProps, Clock.systemUTC());
        var mapper = new ObjectMapper();

        var evaluator = new RbacPolicyEvaluator(
                List.of(new RbacModels.Endpoint(Set.of("GET"), List.of("/api/v1/products"))),
                List.of(new RbacModels.Rule("orders",
                        new RbacModels.Endpoint(Set.of("POST"), List.of("/api/v1/orders")),
                        Set.of("order:create"), RbacModels.Match.ALL)));
        var perms = new RbacPermissionService(null,
                id -> new UserPermissionSnapshot(Long.toString(id), true,
                        id == 1L ? Set.of("order:create") : Set.of("cart:read:own")),
                mapper, "flour:rbac:v1", Duration.ofSeconds(30));
        var filter = new JwtRbacFilter(jwt, perms, evaluator, mapper, 8192);

        // 1. Whitelist passes without token
        var pubReq = new MockHttpServletRequest("GET", "/api/v1/products");
        var pubRes = new MockHttpServletResponse();
        filter.doFilter(pubReq, pubRes, new MockFilterChain());
        assertThat(pubRes.getStatus()).isEqualTo(200);

        // 2. Protected endpoint without token -> 401
        var unauthReq = new MockHttpServletRequest("POST", "/api/v1/orders");
        var unauthRes = new MockHttpServletResponse();
        filter.doFilter(unauthReq, unauthRes, new MockFilterChain());
        assertThat(unauthRes.getStatus()).isEqualTo(401);
        assertThat(unauthRes.getContentAsString()).contains("UNAUTHORIZED");

        // 3. Valid token with permission -> 200 & AuthIdentity attached
        var okReq = new MockHttpServletRequest("POST", "/api/v1/orders");
        okReq.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + jwt.generateAccessToken(1L, "alice"));
        var okRes = new MockHttpServletResponse();
        filter.doFilter(okReq, okRes, new MockFilterChain());
        assertThat(okRes.getStatus()).isEqualTo(200);
        assertThat(AuthIdentity.requireUserId(okReq)).isEqualTo(1L);

        // 4. Valid token without required permission -> 403
        var forbidReq = new MockHttpServletRequest("POST", "/api/v1/orders");
        forbidReq.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + jwt.generateAccessToken(2L, "bob"));
        var forbidRes = new MockHttpServletResponse();
        filter.doFilter(forbidReq, forbidRes, new MockFilterChain());
        assertThat(forbidRes.getStatus()).isEqualTo(403);
        assertThat(forbidRes.getContentAsString()).contains("FORBIDDEN");
    }
}
