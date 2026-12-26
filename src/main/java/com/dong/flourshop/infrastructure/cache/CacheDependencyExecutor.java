package com.dong.flourshop.infrastructure.cache;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.data.redis.RedisConnectionFailureException;

import java.io.IOException;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.sql.SQLTransientException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeoutException;

/**
 * 统一依赖保护：Retry(CircuitBreaker(TimeLimiter(有界执行器)))，隔离 Redis 读写与数据库冷加载。
 */
public class CacheDependencyExecutor {
    public static final String REDIS_READ = "safeCacheRedisRead";
    public static final String REDIS_WRITE = "safeCacheRedisWrite";
    public static final String DATABASE = "safeCacheDatabase";

    private static final Logger log = LoggerFactory.getLogger(CacheDependencyExecutor.class);
    private final RetryRegistry retries;
    private final CircuitBreakerRegistry breakers;
    private final TimeLimiterRegistry timeLimiters;
    private final ThreadPoolExecutor redisWorkers;
    private final ThreadPoolExecutor databaseWorkers;

    public CacheDependencyExecutor(RetryRegistry retries, CircuitBreakerRegistry breakers,
                                   TimeLimiterRegistry timeLimiters,
                                   ThreadPoolExecutor redisWorkers, ThreadPoolExecutor databaseWorkers) {
        this.retries = retries;
        this.breakers = breakers;
        this.timeLimiters = timeLimiters;
        this.redisWorkers = redisWorkers;
        this.databaseWorkers = databaseWorkers;
        for (String name : new String[]{REDIS_READ, REDIS_WRITE, DATABASE}) {
            timeLimiters.timeLimiter(name, () -> TimeLimiterConfig.custom()
                    .timeoutDuration(DATABASE.equals(name) ? Duration.ofMillis(1500) : Duration.ofMillis(250))
                    .cancelRunningFuture(true)
                    .build());
            breakers.circuitBreaker(name, () -> CircuitBreakerConfig.custom()
                    .slidingWindowSize(20)
                    .minimumNumberOfCalls(10)
                    .failureRateThreshold(50)
                    .waitDurationInOpenState(Duration.ofSeconds(10))
                    .ignoreExceptions(IllegalArgumentException.class, InterruptedException.class, RejectedExecutionException.class)
                    .permittedNumberOfCallsInHalfOpenState(2)
                    .build())
                    .getEventPublisher()
                    .onStateTransition(event -> log.warn(
                            "SafeCache circuit transition; dependency={}, transition={}",
                            name, event.getStateTransition()));
            retries.retry(name, () -> RetryConfig.custom()
                    .maxAttempts(2)
                    .waitDuration(Duration.ofMillis(25))
                    .retryOnException(error -> !(error instanceof QueryTimeoutException)
                            && !(error instanceof SQLTimeoutException)
                            && (error instanceof TransientDataAccessException
                            || error instanceof RedisConnectionFailureException
                            || error instanceof SQLTransientException))
                    .build())
                    .getEventPublisher()
                    .onRetry(event -> log.warn(
                            "SafeCache retry; dependency={}, attempt={}, type={}",
                            name, event.getNumberOfRetryAttempts(),
                            event.getLastThrowable().getClass().getSimpleName()));
        }
    }

    public <T> T execute(String name, Callable<T> action) {
        ThreadPoolExecutor pool = DATABASE.equals(name) ? databaseWorkers : redisWorkers;
        Map<String, String> context = MDC.getCopyOfContextMap();
        Callable<T> limited = () -> {
            Future<T> future = pool.submit(() -> {
                Map<String, String> previous = MDC.getCopyOfContextMap();
                try {
                    if (context == null) {
                        MDC.clear();
                    } else {
                        MDC.setContextMap(context);
                    }
                    return action.call();
                } finally {
                    if (previous == null) {
                        MDC.clear();
                    } else {
                        MDC.setContextMap(previous);
                    }
                }
            });
            try {
                return timeLimiters.timeLimiter(name).executeFutureSupplier(() -> future);
            } catch (InterruptedException error) {
                future.cancel(true);
                throw error;
            } finally {
                if (future.isCancelled()) {
                    pool.remove((Runnable) future);
                }
            }
        };
        try {
            return Retry.decorateCallable(retries.retry(name),
                    CircuitBreaker.decorateCallable(breakers.circuitBreaker(name), limited)).call();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new CacheUnavailableException("Cache operation interrupted", error);
        } catch (Exception error) {
            if (error instanceof DataAccessException || error instanceof SQLException || error instanceof IOException
                    || error instanceof TimeoutException || error instanceof CallNotPermittedException
                    || error instanceof RejectedExecutionException) {
                throw new CacheUnavailableException("Cache dependency unavailable: " + name, error);
            }
            if (error instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Unexpected checked exception from cache loader", error);
        }
    }
}
