package com.dong.flourshop.common.idempotent;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 同步方法的 Redis 短窗口防重复提交注解（不替代数据库唯一约束与状态机幂等）。
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Idempotent {
    String prefix() default "idempotent:";
    long expireTime() default 5;
    String message() default "请求已提交，请勿重复操作";
    String key();
}
