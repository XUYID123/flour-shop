package com.dong.flourshop.user.wechat;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.infrastructure.security.JwtTokenService;
import com.dong.flourshop.infrastructure.security.SecurityProperties;
import com.dong.flourshop.user.auth.RefreshTokenStore;
import com.dong.flourshop.user.config.UserAuthProperties;
import com.dong.flourshop.user.mapper.RoleMapper;
import com.dong.flourshop.user.service.PermissionCacheInvalidator;
import com.dong.flourshop.user.vo.AuthTokensVO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WechatAuthServiceTests {
    private static JwtTokenService jwtService;
    private static SecurityProperties.Jwt jwtProps;
    private static UserAuthProperties authProps;

    @BeforeAll
    static void init() throws Exception {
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

    private static PlatformTransactionManager stubTx() {
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        return tm;
    }

    @Test
    void firstWechatLoginCreatesAccountAssignsUserRoleAndIssuesTokens() {
        WechatAuthRepository repo = mock(WechatAuthRepository.class);
        RoleMapper roles = mock(RoleMapper.class);
        PermissionCacheInvalidator invalidator = mock(PermissionCacheInvalidator.class);
        RefreshTokenStore refresh = mock(RefreshTokenStore.class);
        MockWechatAuthClient client = new MockWechatAuthClient();

        WechatSession expected = client.exchangeCode("wx-code-1234");
        when(repo.findByOpenId(expected.openId())).thenReturn(null);
        when(roles.findEnabledRoleIdForShare("USER")).thenReturn(1L);
        when(repo.insertWechatAccount(anyString(), anyString(), eq("面粉客户"), eq(expected.openId()), isNull()))
                .thenReturn(101L);
        when(roles.insertUserRole(101L, 1L)).thenReturn(1);

        var service = new WechatAuthService(client, repo, roles, new BCryptPasswordEncoder(4),
                invalidator, jwtService, refresh, jwtProps, authProps, stubTx());

        AuthTokensVO tokens = service.login(new WechatLoginRequest("wx-code-1234", "  面粉客户  "));
        assertThat(tokens.userId()).isEqualTo("101");
        assertThat(tokens.username()).startsWith("wx_");
        assertThat(tokens.tokenType()).isEqualTo("Bearer");
        verify(invalidator).enqueueUser(101L);
        verify(refresh).save(eq(101L), eq(tokens.refreshToken()));
    }

    @Test
    void disabledWechatAccountIsRejectedAndConcurrentDuplicateRecoversWinner() {
        WechatAuthClient client = mock(WechatAuthClient.class);
        WechatAuthRepository repo = mock(WechatAuthRepository.class);
        RoleMapper roles = mock(RoleMapper.class);
        PermissionCacheInvalidator invalidator = mock(PermissionCacheInvalidator.class);
        RefreshTokenStore refresh = mock(RefreshTokenStore.class);

        when(client.exchangeCode("code-dup")).thenReturn(new WechatSession("openid-dup", "union-dup"));
        when(roles.findEnabledRoleIdForShare("USER")).thenReturn(1L);
        when(repo.findByOpenId("openid-dup"))
                .thenReturn(null)
                .thenReturn(new WechatAuthRepository.Account(202L, "wx_winner001", null, "ENABLED", "union-dup"));
        when(repo.insertWechatAccount(anyString(), anyString(), isNull(), eq("openid-dup"), eq("union-dup")))
                .thenThrow(new DuplicateKeyException("uk_user_account_openid"));

        var service = new WechatAuthService(client, repo, roles, new BCryptPasswordEncoder(4),
                invalidator, jwtService, refresh, jwtProps, authProps, stubTx());

        AuthTokensVO tokens = service.login(new WechatLoginRequest("code-dup", null));
        assertThat(tokens.userId()).isEqualTo("202");
        assertThat(tokens.username()).isEqualTo("wx_winner001");

        // Disabled account must be rejected with FORBIDDEN without issuing refresh token
        when(client.exchangeCode("code-off")).thenReturn(new WechatSession("openid-off", null));
        when(repo.findByOpenId("openid-off"))
                .thenReturn(new WechatAuthRepository.Account(303L, "wx_disabled1", null, "DISABLED", null));
        assertThatThrownBy(() -> service.login(new WechatLoginRequest("code-off", null)))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("FORBIDDEN");
        verify(refresh, never()).save(eq(303L), anyString());
        verify(invalidator, never()).enqueueUser(anyLong());
    }
}
