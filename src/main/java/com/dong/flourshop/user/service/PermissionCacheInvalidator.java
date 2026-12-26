package com.dong.flourshop.user.service;

import com.dong.flourshop.common.auth.PermissionCacheKeys;
import com.dong.flourshop.infrastructure.security.SecurityProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.UUID;

/**
 * 权限缓存可靠失效组件：同事务登记 permission_cache_invalidation 待办表，
 * 提交后立即尝试调用 Redis Lua 原子切换 epoch 并删缓存，失败由后台定时任务退避重试。
 */
@Service
@DependsOnDatabaseInitialization
public class PermissionCacheInvalidator {
    private static final Logger log = LoggerFactory.getLogger(PermissionCacheInvalidator.class);
    private static final RedisScript<Long> INVALIDATE = RedisScript.of(
            new ClassPathResource("redis/rbac-user-invalidate.lua"), Long.class);

    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;
    private final String keyPrefix;

    @org.springframework.beans.factory.annotation.Autowired
    public PermissionCacheInvalidator(JdbcTemplate jdbc, ObjectProvider<StringRedisTemplate> redisProvider,
                                      SecurityProperties securityProperties) {
        this(jdbc, redisProvider.getIfAvailable(), securityProperties.rbac().keyPrefix());
    }

    public PermissionCacheInvalidator(JdbcTemplate jdbc, StringRedisTemplate redis, String keyPrefix) {
        this.jdbc = jdbc;
        this.redis = redis;
        this.keyPrefix = keyPrefix;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueueUser(long userId) {
        jdbc.update("""
                INSERT INTO permission_cache_invalidation(user_id, key_prefix, event_id)
                VALUES (?, ?, ?) AS incoming
                ON DUPLICATE KEY UPDATE event_id = incoming.event_id,
                    attempts = 0,
                    next_attempt_at = CURRENT_TIMESTAMP(3),
                    updated_at = CURRENT_TIMESTAMP(3)
                """, userId, keyPrefix, UUID.randomUUID().toString());
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    flushUser(userId);
                }
            });
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueueRole(long roleId) {
        jdbc.queryForList("SELECT user_id FROM user_role WHERE role_id = ?", Long.class, roleId)
                .forEach(this::enqueueUser);
    }

    private void flushUser(long userId) {
        if (redis == null) {
            return;
        }
        try {
            evict(userId);
        } catch (RuntimeException error) {
            log.warn("Permission invalidation deferred; type={}", error.getClass().getSimpleName());
        }
    }

    @Scheduled(fixedDelay = 1000)
    public void retryPending() {
        if (redis == null) {
            return;
        }
        try {
            var pending = jdbc.query("""
                    SELECT user_id, event_id, attempts
                    FROM permission_cache_invalidation
                    WHERE key_prefix = ? AND next_attempt_at <= CURRENT_TIMESTAMP(3)
                    ORDER BY next_attempt_at
                    LIMIT 50
                    """, (rs, row) -> new Event(rs.getLong(1), rs.getString(2), rs.getInt(3)), keyPrefix);
            pending.forEach(this::invalidate);
        } catch (RuntimeException error) {
            log.warn("Permission invalidation worker unavailable; type={}", error.getClass().getSimpleName());
        }
    }

    private void invalidate(Event event) {
        try {
            evict(event.userId());
            jdbc.update("""
                    DELETE FROM permission_cache_invalidation
                    WHERE user_id = ? AND key_prefix = ? AND event_id = ?
                    """, event.userId(), keyPrefix, event.id());
        } catch (RuntimeException error) {
            int delay = Math.min(60, 1 << Math.min(6, event.attempts()));
            jdbc.update("""
                    UPDATE permission_cache_invalidation
                    SET attempts = attempts + 1,
                        next_attempt_at = TIMESTAMPADD(SECOND, ?, CURRENT_TIMESTAMP(3))
                    WHERE user_id = ? AND key_prefix = ? AND event_id = ?
                    """, delay, event.userId(), keyPrefix, event.id());
            log.warn("Permission invalidation retained for retry; type={}", error.getClass().getSimpleName());
        }
    }

    private void evict(long userId) {
        String id = Long.toString(userId);
        Long deleted = redis.execute(
                INVALIDATE,
                List.of(PermissionCacheKeys.epoch(keyPrefix, id), PermissionCacheKeys.user(keyPrefix, id)),
                UUID.randomUUID().toString());
        if (deleted == null) {
            throw new IllegalStateException("Missing permission invalidation result");
        }
    }

    private record Event(long userId, String id, int attempts) { }
}
