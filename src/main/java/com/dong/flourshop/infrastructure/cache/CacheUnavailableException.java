package com.dong.flourshop.infrastructure.cache;

/**
 * 缓存依赖故障、锁竞争超时或数据损坏统一信号，不代表业务数据不存在。
 */
public class CacheUnavailableException extends RuntimeException {
    public CacheUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }

    public CacheUnavailableException(String message) {
        super(message);
    }
}
