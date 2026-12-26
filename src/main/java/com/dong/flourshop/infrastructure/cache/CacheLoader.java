package com.dong.flourshop.infrastructure.cache;

/**
 * 数据库只读回源函数：返回 null 表示明确不存在，抛出异常表示依赖或业务失败。
 */
@FunctionalInterface
public interface CacheLoader<T> {
    T load() throws Exception;
}
