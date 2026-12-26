package com.dong.flourshop.infrastructure.cache;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RFuture;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SafeCacheTemplateTests {

    record SampleDto(String name, int weight) { }

    private ThreadPoolExecutor redisPool;
    private ThreadPoolExecutor dbPool;
    private StringRedisTemplate redis;
    private ValueOperations<String, String> valueOps;
    private RedissonClient redisson;
    private RLock lock;
    private SafeCacheProperties props;
    private SafeCacheTemplate template;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() throws Exception {
        redisPool = new ThreadPoolExecutor(2, 2, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(16));
        dbPool = new ThreadPoolExecutor(2, 2, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(16));
        redis = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        redisson = mock(RedissonClient.class);
        lock = mock(RLock.class);
        when(redisson.getId()).thenReturn("client-1");
        when(redisson.getLock(anyString())).thenReturn(lock);
        RFuture<Void> unlockFuture = mock(RFuture.class);
        when(lock.unlockAsync(anyLong())).thenReturn(unlockFuture);

        props = new SafeCacheProperties(
                true, "flour:cache:test", Duration.ofSeconds(60), Duration.ofSeconds(10),
                Duration.ofSeconds(15), Duration.ofMillis(200), Duration.ofSeconds(5), 65536,
                new SafeCacheProperties.Redis("127.0.0.1", 16379, "", "", 0, Duration.ofSeconds(1), false, true),
                new SafeCacheProperties.Pool(2, 16),
                new SafeCacheProperties.Pool(2, 16));
        var executor = new CacheDependencyExecutor(
                RetryRegistry.ofDefaults(), CircuitBreakerRegistry.ofDefaults(), TimeLimiterRegistry.ofDefaults(),
                redisPool, dbPool);
        template = new SafeCacheTemplate(redis, redisson, new ObjectMapper(), props, executor);
    }

    @AfterEach
    void tearDown() {
        redisPool.shutdownNow();
        dbPool.shutdownNow();
    }

    @Test
    void returnsCachedValueAndNegativeNullWithoutHittingLoader() {
        AtomicInteger loads = new AtomicInteger();
        when(valueOps.get(anyString())).thenReturn("JSON_V1:{\"name\":\"高筋粉\",\"weight\":5000}");

        SampleDto hit = template.get("product:1", SampleDto.class, () -> {
            loads.incrementAndGet();
            return new SampleDto("db", 1);
        });
        assertThat(hit).isEqualTo(new SampleDto("高筋粉", 5000));
        assertThat(loads.get()).isZero();

        when(valueOps.get(anyString())).thenReturn("NULL_VAL");
        SampleDto miss = template.get("product:999", SampleDto.class, () -> {
            loads.incrementAndGet();
            return new SampleDto("db", 1);
        });
        assertThat(miss).isNull();
        assertThat(loads.get()).isZero();
    }

    @Test
    void coldLoadAcquiresLockFillsCacheAndUnlocks() throws Exception {
        org.mockito.Mockito.doReturn(null).when(valueOps).get(anyString());
        when(lock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class))).thenReturn(1L);

        SampleDto loaded = template.get("product:2", SampleDto.class, () -> new SampleDto("中筋粉", 2500));

        assertThat(loaded).isEqualTo(new SampleDto("中筋粉", 2500));
        verify(lock).unlockAsync(Thread.currentThread().getId());
    }

    @Test
    void rejectsStaleLoadWhenEvictedDuringDatabaseRead() throws Exception {
        org.mockito.Mockito.doReturn(null).when(valueOps).get(anyString());
        when(lock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        // First Lua call (BEGIN) succeeds (1L), second Lua call (FILL) fails (0L) due to concurrent eviction
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenReturn(1L)
                .thenReturn(0L);

        assertThatThrownBy(() -> template.get("product:3", SampleDto.class, () -> new SampleDto("stale", 100)))
                .isInstanceOf(CacheUnavailableException.class);
    }

    @Test
    void invokesFallbackOnRedisFailureAndPreservesBusinessException() throws Exception {
        when(valueOps.get(anyString())).thenThrow(new QueryTimeoutException("redis down"));
        SampleDto degraded = template.get("product:4", SampleDto.class,
                () -> new SampleDto("unused", 0),
                error -> new SampleDto("fallback", 0));
        assertThat(degraded.name()).isEqualTo("fallback");

        org.mockito.Mockito.doReturn(null).when(valueOps).get(anyString());
        when(lock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class))).thenReturn(1L);

        assertThatThrownBy(() -> template.get("product:5", SampleDto.class, () -> {
            throw new BusinessException(ErrorCode.PRODUCT_NOT_FOUND);
        })).isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("PRODUCT_NOT_FOUND");
        verify(redis, never()).delete(anyString());
    }

    @Test
    void jitteredTtlStaysWithinBounds() {
        for (int i = 0; i < 50; i++) {
            Duration ttl = template.jitteredTtl();
            assertThat(ttl).isBetween(Duration.ofSeconds(60), Duration.ofSeconds(70));
        }
    }
}
