package com.dong.flourshop.common.idempotent;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 装配单 Redis 实例上的 @Idempotent 防重切面。
 */
@Configuration(proxyBeanMethods = false)
public class IdempotentConfiguration {

    @Bean
    @ConditionalOnMissingBean
    IdempotentKeyResolver idempotentKeyResolver(@Value("${spring.application.name:flour-shop}") String applicationName) {
        return new IdempotentKeyResolver(applicationName);
    }

    @Bean
    @ConditionalOnBean(StringRedisTemplate.class)
    @ConditionalOnMissingBean
    RedisIdempotentStore redisIdempotentStore(StringRedisTemplate stringRedisTemplate) {
        return new RedisIdempotentStore(stringRedisTemplate);
    }

    @Bean
    @ConditionalOnBean(RedisIdempotentStore.class)
    @ConditionalOnMissingBean
    IdempotentAspect idempotentAspect(RedisIdempotentStore store, IdempotentKeyResolver resolver) {
        return new IdempotentAspect(store, resolver);
    }
}
