package com.dong.flourshop.user.wechat;

import com.dong.flourshop.common.result.Result;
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
 * 微信小程序登录入口（禁用中间代理缓存）。
 */
@RestController
@RequestMapping("/api/auth/wechat")
@ConditionalOnProperty(prefix = "flour.security", name = "enabled", havingValue = "true")
@ConditionalOnBean(WechatAuthService.class)
public class WechatAuthController {
    private final WechatAuthService wechatAuthService;

    public WechatAuthController(WechatAuthService wechatAuthService) {
        this.wechatAuthService = wechatAuthService;
    }

    @PostMapping("/login")
    public ResponseEntity<Result<AuthTokensVO>> login(@Valid @RequestBody WechatLoginRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("Pragma", "no-cache")
                .body(Result.success(wechatAuthService.login(request)));
    }
}
