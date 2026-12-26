package com.dong.flourshop.common;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.idempotent.Idempotent;
import com.dong.flourshop.common.idempotent.IdempotentAspect;
import com.dong.flourshop.common.idempotent.IdempotentKeyResolver;
import com.dong.flourshop.common.idempotent.RedisIdempotentStore;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.lang.reflect.Method;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IdempotentTests {

    static class SampleService {
        @Idempotent(key = "#p0 + ':' + #p1", expireTime = 10, message = "重复下单")
        public String submit(Long userId, String reqId) {
            return "ok:" + reqId;
        }

        @Idempotent(key = "#p0")
        public CompletableFuture<String> asyncSubmit(String reqId) {
            return CompletableFuture.completedFuture(reqId);
        }
    }

    @Test
    void keyResolverHashesCanonicalMethodAndArgs() throws Exception {
        var resolver = new IdempotentKeyResolver("flour-shop");
        Method m = SampleService.class.getMethod("submit", Long.class, String.class);
        Idempotent ann = m.getAnnotation(Idempotent.class);

        String k1 = resolver.resolve(new SampleService(), m, new Object[]{1L, "req-1"}, ann);
        String k2 = resolver.resolve(new SampleService(), m, new Object[]{1L, "req-1"}, ann);
        String k3 = resolver.resolve(new SampleService(), m, new Object[]{2L, "req-1"}, ann);

        assertThat(k1).startsWith("idempotent:").isEqualTo(k2).isNotEqualTo(k3);
        assertThat(k1).doesNotContain("req-1");
    }

    @Test
    void storeFailsClosedOnRedisErrorOrNull() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        var store = new RedisIdempotentStore(redis);

        when(ops.setIfAbsent("k1", "1", Duration.ofSeconds(5))).thenReturn(true);
        assertThat(store.acquire("k1", Duration.ofSeconds(5))).isTrue();

        when(ops.setIfAbsent("k2", "1", Duration.ofSeconds(5))).thenReturn(null);
        assertThatThrownBy(() -> store.acquire("k2", Duration.ofSeconds(5)))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("DEPENDENCY_UNAVAILABLE");

        when(ops.setIfAbsent("k3", "1", Duration.ofSeconds(5))).thenThrow(new QueryTimeoutException("timeout"));
        assertThatThrownBy(() -> store.acquire("k3", Duration.ofSeconds(5)))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("DEPENDENCY_UNAVAILABLE");
    }

    @Test
    void aspectRejectsDuplicateAndAsyncMethods() throws Throwable {
        RedisIdempotentStore store = mock(RedisIdempotentStore.class);
        var aspect = new IdempotentAspect(store, new IdempotentKeyResolver("flour-shop"));
        var target = new SampleService();

        Method syncMethod = SampleService.class.getMethod("submit", Long.class, String.class);
        ProceedingJoinPoint jp = mockJoinPoint(target, syncMethod, new Object[]{7L, "r-1"}, "ok:r-1");

        when(store.acquire(anyString(), eq(Duration.ofSeconds(10)))).thenReturn(true);
        assertThat(aspect.intercept(jp)).isEqualTo("ok:r-1");

        when(store.acquire(anyString(), eq(Duration.ofSeconds(10)))).thenReturn(false);
        assertThatThrownBy(() -> aspect.intercept(jp))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("DUPLICATE_REQUEST");

        Method asyncMethod = SampleService.class.getMethod("asyncSubmit", String.class);
        ProceedingJoinPoint asyncJp = mockJoinPoint(target, asyncMethod, new Object[]{"r-2"}, null);
        assertThatThrownBy(() -> aspect.intercept(asyncJp))
                .isInstanceOf(IllegalStateException.class);
        verify(store, never()).acquire(eq("async"), any());
    }

    private static ProceedingJoinPoint mockJoinPoint(Object target, Method method, Object[] args, Object ret) throws Throwable {
        ProceedingJoinPoint jp = mock(ProceedingJoinPoint.class);
        MethodSignature sig = mock(MethodSignature.class);
        when(jp.getSignature()).thenReturn(sig);
        when(sig.getMethod()).thenReturn(method);
        when(jp.getTarget()).thenReturn(target);
        when(jp.getArgs()).thenReturn(args);
        when(jp.proceed()).thenReturn(ret);
        return jp;
    }
}
