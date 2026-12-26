package com.dong.flourshop.user.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.BizLog;
import com.dong.flourshop.infrastructure.security.JwtTokenService;
import com.dong.flourshop.infrastructure.security.SecurityProperties;
import com.dong.flourshop.user.auth.RefreshTokenStore;
import com.dong.flourshop.user.config.UserAuthProperties;
import com.dong.flourshop.user.dto.UserLoginRequest;
import com.dong.flourshop.user.entity.UserEntity;
import com.dong.flourshop.user.mapper.UserMapper;
import com.dong.flourshop.user.vo.AuthTokensVO;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.function.Supplier;

/**
 * 双 Token 登录、刷新轮换与登出用例：BCrypt 与 Redis 均在数据库事务外执行。
 */
@Service
@ConditionalOnProperty(prefix = "flour.security", name = "enabled", havingValue = "true")
@ConditionalOnBean({JwtTokenService.class, RefreshTokenStore.class})
public class AuthService {
    private final UserMapper users;
    private final PasswordEncoder passwords;
    private final JwtTokenService jwt;
    private final RefreshTokenStore refresh;
    private final SecurityProperties.Jwt jwtProperties;
    private final UserAuthProperties authProperties;
    private final String dummyHash;

    public AuthService(UserMapper users, PasswordEncoder passwords, JwtTokenService jwt,
                       RefreshTokenStore refresh, SecurityProperties securityProperties,
                       UserAuthProperties authProperties) {
        this(users, passwords, jwt, refresh, securityProperties.jwt(), authProperties);
    }

    public AuthService(UserMapper users, PasswordEncoder passwords, JwtTokenService jwt,
                       RefreshTokenStore refresh, SecurityProperties.Jwt jwtProperties,
                       UserAuthProperties authProperties) {
        this.users = users;
        this.passwords = passwords;
        this.jwt = jwt;
        this.refresh = refresh;
        this.jwtProperties = jwtProperties;
        this.authProperties = authProperties;
        this.dummyHash = passwords.encode(RefreshTokenStore.newToken());
    }

    @BizLog(action = "AUTH_LOGIN", bizId = "#result.userId")
    public AuthTokensVO login(UserLoginRequest request) {
        UserEntity user = query(() -> users.selectOne(Wrappers.<UserEntity>lambdaQuery()
                .select(UserEntity::getId, UserEntity::getUsername, UserEntity::getPasswordHash, UserEntity::getStatus)
                .eq(UserEntity::getUsername, request.getUsername())));
        boolean valid = passwords.matches(request.getPassword(), user == null ? dummyHash : user.getPasswordHash());
        if (user == null || !valid || !"ENABLED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }
        String access = jwt.generateAccessToken(user.getId(), user.getUsername());
        String token = RefreshTokenStore.newToken();
        refresh.save(user.getId(), token);
        return tokens(user, access, token, authProperties.refreshTtl().toMillis());
    }

    @BizLog(action = "AUTH_REFRESH", bizId = "#result.userId")
    public AuthTokensVO refresh(String token) {
        long userId = refresh.resolve(token);
        UserEntity user = query(() -> users.selectOne(Wrappers.<UserEntity>lambdaQuery()
                .select(UserEntity::getId, UserEntity::getUsername, UserEntity::getStatus)
                .eq(UserEntity::getId, userId)));
        if (user == null || !"ENABLED".equals(user.getStatus())) {
            refresh.revoke(token);
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }
        String access = jwt.generateAccessToken(user.getId(), user.getUsername());
        String replacement = RefreshTokenStore.newToken();
        long remaining = refresh.rotate(userId, token, replacement);
        return tokens(user, access, replacement, remaining);
    }

    @BizLog(action = "AUTH_LOGOUT")
    public void logout(String token) {
        refresh.revoke(token);
    }

    private AuthTokensVO tokens(UserEntity user, String access, String token, long remainingMillis) {
        return new AuthTokensVO(
                access,
                token,
                "Bearer",
                jwtProperties.accessTtl().toSeconds(),
                Math.max(0, remainingMillis / 1000),
                user.getId().toString(),
                user.getUsername());
    }

    private UserEntity query(Supplier<UserEntity> action) {
        try {
            return action.get();
        } catch (DataAccessException error) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, error);
        }
    }
}
