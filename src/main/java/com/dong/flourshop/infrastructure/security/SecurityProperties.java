package com.dong.flourshop.infrastructure.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 单体认证、动态 RBAC 鉴权与 Redis 滑动窗口防刷配置。
 */
@Validated
@ConfigurationProperties(prefix = "flour.security", ignoreUnknownFields = false)
public record SecurityProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue @Valid @NotNull Jwt jwt,
        @DefaultValue @Valid @NotNull Rbac rbac,
        @Valid List<RbacModels.Endpoint> whitelist,
        @DefaultValue @Valid @NotNull AntiAbuse antiAbuse) {

    public SecurityProperties {
        whitelist = whitelist == null ? List.of() : List.copyOf(whitelist);
    }

    public record Jwt(
            @DefaultValue("") String publicKeyLocation,
            @DefaultValue("") String privateKeyLocation,
            @DefaultValue("flour-shop-user") @NotBlank String issuer,
            @DefaultValue("flour-shop-api") @NotBlank String audience,
            @DefaultValue("15m") @DurationMin(seconds = 30) @DurationMax(hours = 24) Duration accessTtl,
            @DefaultValue("30s") @DurationMin(seconds = 0) @DurationMax(minutes = 2) Duration clockSkew,
            @DefaultValue("8192") @Min(256) @Max(32768) int maxTokenLength) { }

    public record Rbac(
            @DefaultValue("flour:rbac:v1") @Pattern(regexp = "[A-Za-z0-9:_-]{1,80}") String keyPrefix,
            @DefaultValue("30s") @DurationMin(seconds = 1) @DurationMax(minutes = 5) Duration cacheTtl,
            @Valid List<RbacModels.Rule> rules) {
        public Rbac {
            rules = rules == null ? List.of() : List.copyOf(rules);
        }
    }

    public record AntiAbuse(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("120") @Min(1) int requestsPerWindow,
            @DefaultValue("60s") @NotNull @DurationMin(seconds = 1) @DurationMax(days = 1) Duration window,
            @DefaultValue("3") @Min(1) int violationsBeforeBan,
            @DefaultValue("5m") @NotNull @DurationMin(seconds = 1) @DurationMax(days = 1) Duration banDuration,
            @DefaultValue("flour:abuse:v1") @Pattern(regexp = "[A-Za-z0-9:_-]{1,80}") String keyPrefix,
            List<String> trustedProxies,
            Map<@Pattern(regexp = "[a-z][a-z0-9_-]{0,63}") String, @NotNull @Valid PolicyRule> policies) {
        public AntiAbuse {
            trustedProxies = trustedProxies == null ? List.of() : List.copyOf(trustedProxies);
            policies = policies == null ? Map.of() : Map.copyOf(policies);
        }
    }

    public record PolicyRule(
            @Min(1) int limit,
            @DefaultValue("0") @Min(0) int order,
            Set<@Pattern(regexp = "GET|HEAD|POST|PUT|PATCH|DELETE|OPTIONS|TRACE|CONNECT") String> methods,
            @NotEmpty List<@NotBlank @Pattern(regexp = "/.*") String> paths) {
        public PolicyRule {
            methods = methods == null ? Set.of() : Set.copyOf(methods);
            paths = paths == null ? List.of() : List.copyOf(paths);
        }
    }
}
