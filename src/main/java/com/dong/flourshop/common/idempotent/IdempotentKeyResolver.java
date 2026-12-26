package com.dong.flourshop.common.idempotent;

import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.expression.Expression;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 负责 @Idempotent 注解校验、SpEL 计算与防碰撞 SHA-256 Key 规范化。
 */
public class IdempotentKeyResolver {
    private final ExpressionParser parser = new SpelExpressionParser();
    private final DefaultParameterNameDiscoverer parameterNames = new DefaultParameterNameDiscoverer();
    private final ConcurrentMap<String, Expression> expressions = new ConcurrentHashMap<>();
    private final String applicationName;

    public IdempotentKeyResolver(String applicationName) {
        this.applicationName = applicationName;
    }

    public String resolve(Object target, Method method, Object[] args, Idempotent annotation) {
        validate(method, annotation);
        try {
            var context = new MethodBasedEvaluationContext(target, method, args, parameterNames);
            context.setVariable("args", args);
            Object value = expressions.computeIfAbsent(annotation.key(), parser::parseExpression).getValue(context);
            if (!(value instanceof CharSequence || value instanceof Number || value instanceof Boolean
                    || value instanceof UUID || value instanceof Enum<?>)) {
                throw invalid(method);
            }
            String dynamicKey = value.toString();
            if (dynamicKey.isBlank() || dynamicKey.length() > 1024) {
                throw invalid(method);
            }
            String input = part(applicationName) + part(method.toGenericString()) + part(dynamicKey);
            return annotation.prefix() + digest(input);
        } catch (RuntimeException error) {
            throw invalid(method);
        }
    }

    private static void validate(Method method, Idempotent annotation) {
        if (annotation.expireTime() <= 0 || annotation.expireTime() > 31_536_000
                || !annotation.prefix().matches("[A-Za-z0-9:_.-]{1,128}")
                || annotation.key().isBlank() || annotation.key().length() > 1024
                || annotation.message().isBlank() || annotation.message().length() > 256) {
            throw invalid(method);
        }
    }

    private static String part(String value) {
        return value.length() + ":" + value;
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }

    private static IllegalStateException invalid(Method method) {
        return new IllegalStateException(
                "Invalid @Idempotent configuration/key for " + method.getDeclaringClass().getName() + "." + method.getName());
    }
}
