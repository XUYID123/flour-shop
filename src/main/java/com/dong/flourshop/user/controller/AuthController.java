package com.dong.flourshop.user.controller;

import com.dong.flourshop.common.result.Result;
import com.dong.flourshop.user.dto.RefreshTokenRequest;
import com.dong.flourshop.user.dto.UserLoginRequest;
import com.dong.flourshop.user.service.AuthService;
import com.dong.flourshop.user.vo.AuthTokensVO;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 双 Token 认证入口；所有凭据响应均禁止中间代理与浏览器缓存。
 */
@RestController
@RequestMapping("/api/auth")
@ConditionalOnProperty(prefix = "flour.security", name = "enabled", havingValue = "true")
@ConditionalOnBean(AuthService.class)
public class AuthController {
    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/login")
    public ResponseEntity<Result<AuthTokensVO>> login(@Valid @RequestBody UserLoginRequest request) {
        return noCache(auth.login(request));
    }

    @PostMapping("/refresh")
    public ResponseEntity<Result<AuthTokensVO>> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return noCache(auth.refresh(request.getRefreshToken()));
    }

    @PostMapping("/logout")
    public ResponseEntity<Result<Void>> logout(@Valid @RequestBody RefreshTokenRequest request) {
        auth.logout(request.getRefreshToken());
        return noCache(null);
    }

    private static <T> ResponseEntity<Result<T>> noCache(T value) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("Pragma", "no-cache")
                .body(Result.success(value));
    }
}
