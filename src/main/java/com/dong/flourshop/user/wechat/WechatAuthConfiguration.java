package com.dong.flourshop.user.wechat;

import com.dong.flourshop.infrastructure.security.JwtTokenService;
import com.dong.flourshop.infrastructure.security.SecurityProperties;
import com.dong.flourshop.user.auth.RefreshTokenStore;
import com.dong.flourshop.user.config.UserAuthProperties;
import com.dong.flourshop.user.mapper.RoleMapper;
import com.dong.flourshop.user.service.PermissionCacheInvalidator;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WechatAuthProperties.class)
@ConditionalOnProperty(prefix = "flour.user.wechat", name = "enabled", havingValue = "true")
public class WechatAuthConfiguration {

    @Bean
    @Profile({"dev", "test"})
    @ConditionalOnProperty(prefix = "flour.user.wechat", name = "mock-enabled", havingValue = "true")
    @ConditionalOnMissingBean(WechatAuthClient.class)
    WechatAuthClient mockWechatAuthClient() {
        return new MockWechatAuthClient();
    }

    @Bean
    @ConditionalOnProperty(prefix = "flour.user.wechat", name = "mock-enabled", havingValue = "false", matchIfMissing = true)
    @ConditionalOnMissingBean(WechatAuthClient.class)
    WechatAuthClient defaultWechatAuthClient(WechatAuthProperties properties, ObjectMapper objectMapper) {
        return new DefaultWechatAuthClient(properties, objectMapper);
    }

    @Bean
    @ConditionalOnProperty(prefix = "flour.security", name = "enabled", havingValue = "true")
    @ConditionalOnBean({WechatAuthClient.class, JwtTokenService.class, RefreshTokenStore.class})
    WechatAuthService wechatAuthService(WechatAuthClient wechatClient,
                                        WechatAuthRepository repository,
                                        RoleMapper roleMapper,
                                        PasswordEncoder passwordEncoder,
                                        PermissionCacheInvalidator permissionInvalidator,
                                        JwtTokenService jwt,
                                        RefreshTokenStore refresh,
                                        SecurityProperties securityProperties,
                                        UserAuthProperties authProperties,
                                        PlatformTransactionManager transactionManager) {
        return new WechatAuthService(
                wechatClient, repository, roleMapper, passwordEncoder, permissionInvalidator,
                jwt, refresh, securityProperties.jwt(), authProperties, transactionManager);
    }
}
