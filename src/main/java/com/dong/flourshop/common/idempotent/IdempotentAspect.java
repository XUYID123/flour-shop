package com.dong.flourshop.common.idempotent;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.BridgeMethodResolver;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Async;
import org.springframework.util.ClassUtils;

import java.lang.reflect.Method;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Future;

/**
 * 方法入口防重切面：外包于事务切面之外，占位成功后才执行业务，窗口内不提前删 Key。
 */
@Aspect
@Order(Ordered.HIGHEST_PRECEDENCE + 100)
public class IdempotentAspect {
    private final RedisIdempotentStore store;
    private final IdempotentKeyResolver keys;

    public IdempotentAspect(RedisIdempotentStore store, IdempotentKeyResolver keys) {
        this.store = store;
        this.keys = keys;
    }

    @Around("@annotation(com.dong.flourshop.common.idempotent.Idempotent)")
    public Object intercept(ProceedingJoinPoint joinPoint) throws Throwable {
        Method declared = ((MethodSignature) joinPoint.getSignature()).getMethod();
        Method method = BridgeMethodResolver.findBridgedMethod(
                AopUtils.getMostSpecificMethod(declared, joinPoint.getTarget().getClass()));
        Idempotent annotation = AnnotatedElementUtils.findMergedAnnotation(method, Idempotent.class);
        if (annotation == null) {
            annotation = AnnotatedElementUtils.findMergedAnnotation(declared, Idempotent.class);
        }
        if (annotation == null) {
            throw new IllegalStateException("Missing @Idempotent method annotation");
        }
        assertSynchronous(method);
        String key = keys.resolve(joinPoint.getTarget(), method, joinPoint.getArgs(), annotation);
        if (!store.acquire(key, Duration.ofSeconds(annotation.expireTime()))) {
            throw new BusinessException(ErrorCode.DUPLICATE_REQUEST, annotation.message());
        }
        return joinPoint.proceed();
    }

    private static void assertSynchronous(Method method) {
        Class<?> type = method.getReturnType();
        boolean publisher = ClassUtils.getAllInterfacesForClassAsSet(type).stream()
                .anyMatch(contract -> contract.getName().equals("org.reactivestreams.Publisher"));
        if (Future.class.isAssignableFrom(type) || CompletionStage.class.isAssignableFrom(type) || publisher
                || type.getName().equals("org.reactivestreams.Publisher")
                || AnnotatedElementUtils.hasAnnotation(method, Async.class)
                || AnnotatedElementUtils.hasAnnotation(method.getDeclaringClass(), Async.class)) {
            throw new IllegalStateException("@Idempotent supports synchronous methods only");
        }
    }
}
