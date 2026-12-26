package com.dong.flourshop.infrastructure.security;

import com.dong.flourshop.common.auth.PermissionCacheKeys;
import com.dong.flourshop.common.auth.UserPermissionLoader;
import com.dong.flourshop.common.auth.UserPermissionSnapshot;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 单体 RBAC 权限加载与 Redis 缓存服务：
 * - 命中缓存直接返回；未命中时通过 epoch Lua 防旧值污染回填；
 * - 权限变更后由 user 域调用 invalidateUser 原子切换 epoch 并删除缓存；
 * - Redis 或回源失败时遵循 fail-closed 抛出 DEPENDENCY_UNAVAILABLE (503)。
 */
public class RbacPermissionService {
    private static final Logger log = LoggerFactory.getLogger(RbacPermissionService.class);
    private static final RedisScript<String> EPOCH_SCRIPT = RedisScript.of(
            new ClassPathResource("redis/rbac-user-epoch.lua"), String.class);
    private static final RedisScript<Long> FILL_SCRIPT = RedisScript.of(
            new ClassPathResource("redis/rbac-user-fill.lua"), Long.class);
    private static final RedisScript<Long> INVALIDATE_SCRIPT = RedisScript.of(
            new ClassPathResource("redis/rbac-user-invalidate.lua"), Long.class);

    private final StringRedisTemplate redis;
    private final UserPermissionLoader loader;
    private final ObjectMapper objectMapper;
    private final String keyPrefix;
    private final Duration cacheTtl;

    public RbacPermissionService(StringRedisTemplate redis, UserPermissionLoader loader,
                                 ObjectMapper objectMapper, String keyPrefix, Duration cacheTtl) {
        this.redis = redis;
        this.loader = Objects.requireNonNull(loader, "loader");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.keyPrefix = Objects.requireNonNull(keyPrefix, "keyPrefix");
        this.cacheTtl = Objects.requireNonNull(cacheTtl, "cacheTtl");
    }

    public UserPermissionSnapshot loadPermissions(long userId) {
        String userIdText = Long.toString(userId);
        if (redis == null) {
            return loadAuthoritative(userId, userIdText);
        }
        String userKey = PermissionCacheKeys.user(keyPrefix, userIdText);
        String epochKey = PermissionCacheKeys.epoch(keyPrefix, userIdText);
        try {
            String cached = redis.opsForValue().get(userKey);
            if (cached != null) {
                return decode(cached, userIdText);
            }
            String epoch = redis.execute(EPOCH_SCRIPT, List.of(epochKey), UUID.randomUUID().toString());
            if (epoch == null || epoch.isBlank()) {
                throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
            }
            UserPermissionSnapshot snapshot = loadAuthoritative(userId, userIdText);
            String encoded = encode(snapshot);
            Long filled = redis.execute(
                    FILL_SCRIPT,
                    List.of(epochKey, userKey),
                    epoch, encoded, Long.toString(cacheTtl.toMillis()));
            if (!Long.valueOf(1).equals(filled)) {
                // 并发发生了权限失效：直接以最新库读或拒绝旧结果，这里再次回源一次保障一致
                return loadAuthoritative(userId, userIdText);
            }
            return snapshot;
        } catch (BusinessException error) {
            throw error;
        } catch (RuntimeException error) {
            log.warn("RBAC permission lookup failed; type={}", error.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }
    }

    public void invalidateUser(long userId) {
        if (redis == null) {
            return;
        }
        String userIdText = Long.toString(userId);
        String epochKey = PermissionCacheKeys.epoch(keyPrefix, userIdText);
        String userKey = PermissionCacheKeys.user(keyPrefix, userIdText);
        redis.execute(INVALIDATE_SCRIPT, List.of(epochKey, userKey), UUID.randomUUID().toString());
    }

    private UserPermissionSnapshot loadAuthoritative(long userId, String expectedUserId) {
        try {
            UserPermissionSnapshot snapshot = loader.load(userId);
            if (snapshot == null || !expectedUserId.equals(snapshot.userId())) {
                throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
            }
            return snapshot;
        } catch (BusinessException error) {
            throw error;
        } catch (RuntimeException error) {
            log.warn("RBAC authoritative loader failed; type={}", error.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }
    }

    private UserPermissionSnapshot decode(String json, String expectedUserId) {
        try {
            if (json.length() > 262_144) {
                throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
            }
            UserPermissionSnapshot snapshot = objectMapper.readValue(json, UserPermissionSnapshot.class);
            if (snapshot == null || !expectedUserId.equals(snapshot.userId())) {
                throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
            }
            return snapshot;
        } catch (JsonProcessingException error) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }
    }

    private String encode(UserPermissionSnapshot snapshot) {
        try {
            String json = objectMapper.writeValueAsString(snapshot);
            if (json.length() > 262_144) {
                throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
            }
            return json;
        } catch (JsonProcessingException error) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }
    }
}
