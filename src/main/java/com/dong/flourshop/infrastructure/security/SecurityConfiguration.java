package com.dong.flourshop.infrastructure.security;

import com.dong.flourshop.common.auth.UserPermissionLoader;
import com.dong.flourshop.common.auth.UserPermissionSnapshot;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.io.ResourceLoader;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.util.Set;

/**
 * 装配单体 JWT 验签、动态 RBAC 鉴权与滑动窗口防刷过滤器。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SecurityProperties.class)
public class SecurityConfiguration {

    @Bean
    @ConditionalOnMissingBean
    Clock securityClock() {
        return Clock.systemUTC();
    }

    @Bean
    @ConditionalOnMissingBean
    ClientIpResolver clientIpResolver(SecurityProperties properties) {
        return new ClientIpResolver(properties.antiAbuse().trustedProxies());
    }

    @Bean
    @ConditionalOnMissingBean
    RbacPolicyEvaluator rbacPolicyEvaluator(SecurityProperties properties) {
        return new RbacPolicyEvaluator(properties.whitelist(), properties.rbac().rules());
    }

    @Bean
    @ConditionalOnProperty(prefix = "flour.security", name = "enabled", havingValue = "true")
    @ConditionalOnMissingBean
    JwtTokenService jwtTokenService(SecurityProperties properties, ResourceLoader resourceLoader, Clock clock) {
        var jwt = properties.jwt();
        RSAPublicKey publicKey = RsaKeyLoader.loadPublicKey(resourceLoader, jwt.publicKeyLocation());
        RSAPrivateKey privateKey = jwt.privateKeyLocation() != null && !jwt.privateKeyLocation().isBlank()
                ? RsaKeyLoader.loadPrivateKey(resourceLoader, jwt.privateKeyLocation())
                : null;
        return new JwtTokenService(privateKey, publicKey, jwt, clock);
    }

    @Bean
    @ConditionalOnProperty(prefix = "flour.security", name = "enabled", havingValue = "true")
    @ConditionalOnMissingBean
    RbacPermissionService rbacPermissionService(
            ObjectProvider<StringRedisTemplate> redisProvider,
            ObjectProvider<UserPermissionLoader> loaderProvider,
            ObjectMapper objectMapper,
            SecurityProperties properties) {
        UserPermissionLoader loader = loaderProvider.getIfAvailable(
                () -> userId -> new UserPermissionSnapshot(Long.toString(userId), false, Set.of()));
        return new RbacPermissionService(
                redisProvider.getIfAvailable(),
                loader,
                objectMapper,
                properties.rbac().keyPrefix(),
                properties.rbac().cacheTtl());
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnProperty(prefix = "flour.security.anti-abuse", name = "enabled", havingValue = "true")
    @ConditionalOnBean(StringRedisTemplate.class)
    @ConditionalOnMissingBean(name = "antiAbuseFilterRegistration")
    FilterRegistrationBean<AntiAbuseFilter> antiAbuseFilterRegistration(
            ClientIpResolver ipResolver,
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            SecurityProperties properties) {
        var limiter = new RedisAbuseLimiter(redis, properties.antiAbuse());
        var filter = new AntiAbuseFilter(ipResolver, limiter, objectMapper, properties.antiAbuse());
        var registration = new FilterRegistrationBean<>(filter);
        registration.setName("antiAbuseFilter");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        registration.addUrlPatterns("/api/*", "/callbacks/*");
        return registration;
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnProperty(prefix = "flour.security", name = "enabled", havingValue = "true")
    @ConditionalOnBean({JwtTokenService.class, RbacPermissionService.class})
    @ConditionalOnMissingBean(name = "jwtRbacFilterRegistration")
    FilterRegistrationBean<JwtRbacFilter> jwtRbacFilterRegistration(
            JwtTokenService jwtTokenService,
            RbacPermissionService permissionService,
            RbacPolicyEvaluator evaluator,
            ObjectMapper objectMapper,
            SecurityProperties properties) {
        var filter = new JwtRbacFilter(
                jwtTokenService, permissionService, evaluator, objectMapper, properties.jwt().maxTokenLength());
        var registration = new FilterRegistrationBean<>(filter);
        registration.setName("jwtRbacFilter");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 20);
        registration.addUrlPatterns("/api/*");
        return registration;
    }
}
