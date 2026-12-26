package com.dong.flourshop.user.auth;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.user.config.UserAuthProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Refresh Token 单用户单会话 Redis 存储：
 * 主键存 UUID，SHA-256 反向索引支持无 userId 定位；登录替换、轮换与登出均通过 Lua 原子比较修改。
 * 注意：当前为单机 Redis 部署，若未来迁移至 Redis Cluster 需统一 Hash Tag 对齐多键脚本。
 */
@Component
@ConditionalOnProperty(prefix = "flour.security", name = "enabled", havingValue = "true")
@ConditionalOnBean(StringRedisTemplate.class)
public class RefreshTokenStore {
    private static final Logger log = LoggerFactory.getLogger(RefreshTokenStore.class);

    private static final RedisScript<Long> LOGIN = RedisScript.of("""
            if (redis.call('GET', KEYS[1]) or '') ~= ARGV[1] then return 0 end
            redis.call('PSETEX', KEYS[1], ARGV[4], ARGV[2])
            redis.call('PSETEX', KEYS[2], ARGV[4], ARGV[3])
            if ARGV[1] ~= '' then redis.call('DEL', KEYS[3]) end
            return 1
            """, Long.class);

    private static final RedisScript<Long> VALIDATE = RedisScript.of("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] or redis.call('GET', KEYS[2]) ~= ARGV[2] then return -1 end
            return redis.call('PTTL', KEYS[1])
            """, Long.class);

    private static final RedisScript<Long> ROTATE = RedisScript.of("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] or redis.call('GET', KEYS[2]) ~= ARGV[3] then return -1 end
            local ttl = redis.call('PTTL', KEYS[1])
            if ttl <= 0 then return -1 end
            redis.call('PSETEX', KEYS[1], ttl, ARGV[2])
            redis.call('PSETEX', KEYS[3], ttl, ARGV[3])
            redis.call('DEL', KEYS[2])
            return ttl
            """, Long.class);

    private static final RedisScript<Long> REVOKE = RedisScript.of("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] or redis.call('GET', KEYS[2]) ~= ARGV[2] then return 0 end
            return redis.call('DEL', KEYS[1], KEYS[2])
            """, Long.class);

    private final StringRedisTemplate redis;
    private final UserAuthProperties properties;

    public RefreshTokenStore(StringRedisTemplate redis, UserAuthProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    public void save(long userId, String token) {
        validateFormat(token);
        execute("login", () -> {
            for (int attempt = 0; attempt < 3; attempt++) {
                String old = redis.opsForValue().get(userKey(userId));
                if (old != null && !canonicalUuid(old)) {
                    throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
                }
                Long saved = redis.execute(
                        LOGIN,
                        List.of(userKey(userId), lookupKey(token), old == null ? lookupKey(token) : lookupKey(old)),
                        old == null ? "" : old,
                        token,
                        Long.toString(userId),
                        Long.toString(properties.refreshTtl().toMillis()));
                if (Long.valueOf(1).equals(saved)) {
                    return true;
                }
            }
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        });
    }

    public long resolve(String token) {
        validateFormat(token);
        return execute("resolve", () -> {
            String value = redis.opsForValue().get(lookupKey(token));
            if (value == null) {
                throw invalid();
            }
            long userId = parseUserId(value);
            Long ttl = redis.execute(VALIDATE, List.of(userKey(userId), lookupKey(token)), token, value);
            if (ttl == null || ttl <= 0) {
                throw invalid();
            }
            return userId;
        });
    }

    public long rotate(long userId, String old, String replacement) {
        validateFormat(old);
        validateFormat(replacement);
        return execute("rotate", () -> {
            Long ttl = redis.execute(
                    ROTATE,
                    List.of(userKey(userId), lookupKey(old), lookupKey(replacement)),
                    old, replacement, Long.toString(userId));
            if (ttl == null || ttl <= 0) {
                throw invalid();
            }
            return ttl;
        });
    }

    public void revoke(String token) {
        validateFormat(token);
        execute("logout", () -> {
            String value = redis.opsForValue().get(lookupKey(token));
            if (value != null) {
                redis.execute(REVOKE, List.of(userKey(parseUserId(value)), lookupKey(token)), token, value);
            }
            return true;
        });
    }

    public String userKey(long userId) {
        return properties.keyPrefix() + ":refresh_token:{" + userId + "}";
    }

    public String lookupKey(String token) {
        try {
            return properties.keyPrefix() + ":refresh_lookup:" + HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    public static String newToken() {
        return UUID.randomUUID().toString();
    }

    private static boolean canonicalUuid(String token) {
        return token != null && token.matches("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");
    }

    private static void validateFormat(String token) {
        if (!canonicalUuid(token)) {
            throw invalid();
        }
    }

    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
    }

    private static long parseUserId(String value) {
        try {
            if (!value.matches("[1-9][0-9]{0,18}")) {
                throw new NumberFormatException();
            }
            return Long.parseLong(value);
        } catch (NumberFormatException error) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }
    }

    private <T> T execute(String operation, Supplier<T> action) {
        try {
            return action.get();
        } catch (DataAccessException error) {
            log.warn("Auth token store unavailable; operation={}, type={}", operation, error.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }
    }
}
