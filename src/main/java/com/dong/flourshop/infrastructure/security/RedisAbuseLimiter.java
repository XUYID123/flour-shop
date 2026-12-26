package com.dong.flourshop.infrastructure.security;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * 基于 Redis Lua 的滑动窗口防刷与违规临时封禁执行器；Redis 异常时遵循 fail-closed 抛出 503。
 */
public class RedisAbuseLimiter {
    private static final Logger log = LoggerFactory.getLogger(RedisAbuseLimiter.class);
    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> SCRIPT = RedisScript.of(
            new ClassPathResource("redis/anti-abuse.lua"), List.class);

    private final StringRedisTemplate redis;
    private final SecurityProperties.AntiAbuse properties;

    public RedisAbuseLimiter(StringRedisTemplate redis, SecurityProperties.AntiAbuse properties) {
        this.redis = redis;
        this.properties = properties;
    }

    public Decision check(String policy, String clientIp, int limit) {
        String slot = digest(policy + ":" + clientIp);
        String base = properties.keyPrefix() + ":{" + slot + "}";
        try {
            List<?> values = redis.execute(
                    SCRIPT,
                    List.of(base + ":events", base + ":violations", base + ":ban"),
                    Long.toString(properties.window().toMillis()),
                    Integer.toString(limit),
                    UUID.randomUUID().toString(),
                    Integer.toString(properties.violationsBeforeBan()),
                    Long.toString(properties.banDuration().toMillis()));
            if (values == null || values.size() < 4) {
                throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
            }
            boolean allowed = ((Number) values.get(0)).longValue() == 1;
            long retryAfterSeconds = (((Number) values.get(1)).longValue() + 999) / 1000;
            boolean banned = ((Number) values.get(2)).longValue() == 1;
            long count = ((Number) values.get(3)).longValue();
            return new Decision(allowed, Math.max(retryAfterSeconds, allowed ? 0 : 1), banned, count);
        } catch (BusinessException error) {
            throw error;
        } catch (RuntimeException error) {
            log.warn("Anti-abuse Redis unavailable; policy={}, type={}", policy, error.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    public record Decision(boolean allowed, long retryAfterSeconds, boolean banned, long count) { }
}
