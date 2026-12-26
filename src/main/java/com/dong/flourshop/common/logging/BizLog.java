package com.dong.flourshop.common.logging;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 同步 Service 操作摘要日志；仅提取标量业务 ID，严禁输出完整参数、结果或凭据。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface BizLog {
    String action();
    String bizId() default "";
    Level level() default Level.INFO;

    enum Level { INFO, DEBUG }
}
