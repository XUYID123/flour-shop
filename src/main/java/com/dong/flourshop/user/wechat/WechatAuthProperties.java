package com.dong.flourshop.user.wechat;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 微信小程序登录配置：AppID 与 AppSecret 仅通过环境变量注入，支持 dev/test 本地 Mock。
 */
@ConfigurationProperties(prefix = "flour.user.wechat")
public record WechatAuthProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("false") boolean mockEnabled,
        @DefaultValue("") String appId,
        @DefaultValue("") String appSecret,
        @DefaultValue("https://api.weixin.qq.com") String apiBaseUrl,
        @DefaultValue("5000") int timeoutMs) {
}
