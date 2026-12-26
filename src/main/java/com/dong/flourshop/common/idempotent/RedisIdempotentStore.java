package com.dong.flourshop.common.idempotent;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

/**
 * 单 Key 原子占位存储（SET NX EX），Redis 异常时遵循 fail-closed 抛出 503。
 */
public class RedisIdempotentStore {
    private static final Logger log = LoggerFactory.getLogger(RedisIdempotentStore.class);
    private final StringRedisTemplate redis;

    public RedisIdempotentStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public boolean acquire(String key, Duration ttl) {
        try {
            Boolean acquired = redis.opsForValue().setIfAbsent(key, "1", ttl);
            if (acquired == null) {
                throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
            }
            return acquired;
        } catch (DataAccessException error) {
            log.warn("Idempotent Redis unavailable; type={}", error.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }
    }
}
