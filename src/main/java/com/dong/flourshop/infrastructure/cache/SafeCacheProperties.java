package com.dong.flourshop.infrastructure.cache;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * SafeCacheTemplate 配置，支持单 Redis 实例的缓存读写与 Redisson 分布式锁。
 */
@Validated
@ConfigurationProperties(prefix = "flour.cache", ignoreUnknownFields = false)
public record SafeCacheProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("flour:cache:v1") @Pattern(regexp = "[a-zA-Z0-9:_-]{1,100}") String namespace,
        @DefaultValue("5m") @DurationMin(millis = 1) @DurationMax(days = 30) Duration ttl,
        @DefaultValue("60s") @DurationMin(millis = 0) @DurationMax(days = 1) Duration jitter,
        @DefaultValue("15s") @DurationMin(millis = 1) @DurationMax(minutes = 5) Duration nullTtl,
        @DefaultValue("1s") @DurationMin(millis = 0) @DurationMax(seconds = 10) Duration lockWait,
        @DefaultValue("10s") @DurationMin(millis = 1) @DurationMax(minutes = 5) Duration lockLease,
        @DefaultValue("262144") @Min(128) @Max(10485760) int maxValueBytes,
        @DefaultValue @Valid Redis redis,
        @DefaultValue @Valid Pool redisPool,
        @DefaultValue @Valid Pool databasePool) {

    @AssertTrue(message = "null-ttl must not exceed ttl")
    public boolean isNullTtlShortEnough() {
        return nullTtl != null && ttl != null && nullTtl.compareTo(ttl) <= 0;
    }

    public record Redis(
            @DefaultValue("127.0.0.1") @NotBlank String host,
            @DefaultValue("16379") @Min(1) @Max(65535) int port,
            @DefaultValue("") String username,
            @DefaultValue("") String password,
            @DefaultValue("0") @Min(0) int database,
            @DefaultValue("1s") @DurationMin(millis = 1) @DurationMax(seconds = 10) Duration timeout,
            @DefaultValue("false") boolean ssl,
            @DefaultValue("true") boolean lazyInitialization) { }

    public record Pool(
            @DefaultValue("8") @Min(1) @Max(128) int threads,
            @DefaultValue("32") @Min(1) @Max(10000) int queueCapacity) { }
}
