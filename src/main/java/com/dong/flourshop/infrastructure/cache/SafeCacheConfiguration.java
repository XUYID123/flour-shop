package com.dong.flourshop.infrastructure.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.redisson.config.Config;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 按开关装配 SafeCacheTemplate、Redisson 锁客户端与 Resilience4j 隔离池。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "flour.cache", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(SafeCacheProperties.class)
public class SafeCacheConfiguration {

    @Bean
    @ConditionalOnMissingBean
    RetryRegistry safeCacheRetryRegistry() {
        return RetryRegistry.ofDefaults();
    }

    @Bean
    @ConditionalOnMissingBean
    CircuitBreakerRegistry safeCacheCircuitBreakerRegistry() {
        return CircuitBreakerRegistry.ofDefaults();
    }

    @Bean
    @ConditionalOnMissingBean
    TimeLimiterRegistry safeCacheTimeLimiterRegistry() {
        return TimeLimiterRegistry.ofDefaults();
    }

    @Bean(name = "safeCacheRedisson", destroyMethod = "shutdown")
    @ConditionalOnMissingBean(name = "safeCacheRedisson")
    RedissonClient safeCacheRedisson(SafeCacheProperties properties) {
        var p = properties.redis();
        Config config = new Config();
        config.setLazyInitialization(p.lazyInitialization());
        config.setNettyThreads(2);
        config.setThreads(2);
        config.setCodec(StringCodec.INSTANCE);
        String host = p.host().contains(":") && !p.host().startsWith("[") ? "[" + p.host() + "]" : p.host();
        var server = config.useSingleServer()
                .setAddress((p.ssl() ? "rediss://" : "redis://") + host + ":" + p.port())
                .setDatabase(p.database())
                .setConnectTimeout(Math.toIntExact(p.timeout().toMillis()))
                .setTimeout(Math.toIntExact(p.timeout().toMillis()))
                .setRetryAttempts(0)
                .setConnectionMinimumIdleSize(1)
                .setConnectionPoolSize(8)
                .setSubscriptionConnectionMinimumIdleSize(1)
                .setSubscriptionConnectionPoolSize(2);
        if (p.username() != null && !p.username().isBlank()) {
            server.setUsername(p.username());
        }
        if (p.password() != null && !p.password().isEmpty()) {
            server.setPassword(p.password());
        }
        return Redisson.create(config);
    }

    @Bean(name = "safeCacheRedisWorkers", destroyMethod = "shutdownNow")
    ThreadPoolExecutor safeCacheRedisWorkers(SafeCacheProperties properties) {
        return pool("safe-cache-redis", properties.redisPool());
    }

    @Bean(name = "safeCacheDatabaseWorkers", destroyMethod = "shutdownNow")
    ThreadPoolExecutor safeCacheDatabaseWorkers(SafeCacheProperties properties) {
        return pool("safe-cache-db", properties.databasePool());
    }

    @Bean
    @ConditionalOnMissingBean
    CacheDependencyExecutor cacheDependencyExecutor(
            RetryRegistry retries,
            CircuitBreakerRegistry breakers,
            TimeLimiterRegistry timeLimiters,
            @Qualifier("safeCacheRedisWorkers") ThreadPoolExecutor redisWorkers,
            @Qualifier("safeCacheDatabaseWorkers") ThreadPoolExecutor databaseWorkers) {
        return new CacheDependencyExecutor(retries, breakers, timeLimiters, redisWorkers, databaseWorkers);
    }

    @Bean
    @ConditionalOnMissingBean
    SafeCacheTemplate safeCacheTemplate(
            StringRedisTemplate stringRedisTemplate,
            @Qualifier("safeCacheRedisson") RedissonClient redisson,
            ObjectMapper objectMapper,
            SafeCacheProperties properties,
            CacheDependencyExecutor dependencies) {
        return new SafeCacheTemplate(stringRedisTemplate, redisson, objectMapper, properties, dependencies);
    }

    private static ThreadPoolExecutor pool(String prefix, SafeCacheProperties.Pool properties) {
        AtomicInteger ids = new AtomicInteger();
        return new ThreadPoolExecutor(
                properties.threads(), properties.threads(), 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(properties.queueCapacity()),
                task -> {
                    Thread thread = new Thread(task, prefix + "-" + ids.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }
}
