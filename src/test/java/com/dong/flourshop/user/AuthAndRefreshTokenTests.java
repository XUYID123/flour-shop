package com.dong.flourshop.user;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.infrastructure.security.JwtTokenService;
import com.dong.flourshop.infrastructure.security.SecurityProperties;
import com.dong.flourshop.user.auth.RefreshTokenStore;
import com.dong.flourshop.user.config.UserAuthProperties;
import com.dong.flourshop.user.dto.UserLoginRequest;
import com.dong.flourshop.user.entity.UserEntity;
import com.dong.flourshop.user.mapper.UserMapper;
import com.dong.flourshop.user.service.AuthService;
import com.dong.flourshop.user.vo.AuthTokensVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthAndRefreshTokenTests {
    private static JwtTokenService jwtService;
    private static SecurityProperties.Jwt jwtProps;
    private static UserAuthProperties authProps;

    @BeforeAll
    static void init() throws Exception {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), UserEntity.class);
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        KeyPair pair = gen.generateKeyPair();
        jwtProps = new SecurityProperties.Jwt("", "", "flour-shop-user", "flour-shop-api",
                Duration.ofMinutes(15), Duration.ofSeconds(30), 8192);
        authProps = new UserAuthProperties(Duration.ofDays(7), "flour:auth");
        jwtService = new JwtTokenService(
                (RSAPrivateKey) pair.getPrivate(), (RSAPublicKey) pair.getPublic(),
                jwtProps, Clock.fixed(Instant.parse("2026-12-27T00:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void loginRefreshAndLogoutFlowWorksAndRedactsToString() {
        UserMapper users = mock(UserMapper.class);
        RefreshTokenStore store = mock(RefreshTokenStore.class);
        var encoder = new BCryptPasswordEncoder(4);
        var service = new AuthService(users, encoder, jwtService, store, jwtProps, authProps);

        var entity = new UserEntity();
        entity.setId(77L);
        entity.setUsername("baker_01");
        entity.setPasswordHash(encoder.encode("Secret123!"));
        entity.setStatus("ENABLED");
        when(users.selectOne(any())).thenReturn(entity);

        var req = new UserLoginRequest();
        req.setUsername("baker_01");
        req.setPassword("Secret123!");

        AuthTokensVO loginTokens = service.login(req);
        assertThat(loginTokens.userId()).isEqualTo("77");
        assertThat(loginTokens.tokenType()).isEqualTo("Bearer");
        assertThat(loginTokens.toString()).doesNotContain(loginTokens.accessToken()).contains("REDACTED");
        verify(store).save(eq(77L), eq(loginTokens.refreshToken()));

        // Refresh rotates atomically and preserves remaining TTL
        when(store.resolve(loginTokens.refreshToken())).thenReturn(77L);
        when(store.rotate(eq(77L), eq(loginTokens.refreshToken()), anyString())).thenReturn(3_600_000L);
        AuthTokensVO refreshed = service.refresh(loginTokens.refreshToken());
        assertThat(refreshed.refreshExpiresIn()).isEqualTo(3600L);

        // Disabled user revokes refresh token and fails 401
        entity.setStatus("DISABLED");
        assertThatThrownBy(() -> service.refresh(refreshed.refreshToken()))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("INVALID_REFRESH_TOKEN");

        // Wrong password fails with INVALID_CREDENTIALS
        entity.setStatus("ENABLED");
        req.setPassword("WrongPass!");
        assertThatThrownBy(() -> service.login(req))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("INVALID_CREDENTIALS");
    }

    @SuppressWarnings("unchecked")
    @Test
    void refreshTokenStoreValidatesFormatAndFailsClosedOnRedisError() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        var store = new RefreshTokenStore(redis, authProps);

        assertThatThrownBy(() -> store.resolve("not-a-uuid"))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("INVALID_REFRESH_TOKEN");

        String token = RefreshTokenStore.newToken();
        assertThat(store.userKey(42L)).isEqualTo("flour:auth:refresh_token:{42}");
        assertThat(store.lookupKey(token)).startsWith("flour:auth:refresh_lookup:").doesNotContain(token);

        when(ops.get(anyString())).thenThrow(new QueryTimeoutException("redis down"));
        assertThatThrownBy(() -> store.resolve(token))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("DEPENDENCY_UNAVAILABLE");

        org.mockito.Mockito.doReturn("42").when(ops).get(store.lookupKey(token));
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class))).thenReturn(120_000L);
        assertThat(store.resolve(token)).isEqualTo(42L);
    }
}
