package com.dong.flourshop.infrastructure.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * 同步旁路缓存模板：短 TTL 空值防穿透、Redisson 双重检查+加载代号防击穿与旧值污染、随机 TTL 防雪崩。
 */
public class SafeCacheTemplate {
    private static final Logger log = LoggerFactory.getLogger(SafeCacheTemplate.class);
    private static final String NULL_VAL = "NULL_VAL";
    private static final String JSON_PREFIX = "JSON_V1:";

    private static final RedisScript<Long> BEGIN = RedisScript.of("""
            if redis.call('HEXISTS', KEYS[1], ARGV[1]) ~= 1 then return 0 end
            redis.call('PSETEX', KEYS[2], ARGV[3], ARGV[2])
            return 1
            """, Long.class);

    private static final RedisScript<Long> FILL = RedisScript.of("""
            if redis.call('HEXISTS', KEYS[1], ARGV[1]) ~= 1
                or redis.call('GET', KEYS[2]) ~= ARGV[2] then return 0 end
            redis.call('PSETEX', KEYS[3], ARGV[4], ARGV[3])
            return 1
            """, Long.class);

    private static final RedisScript<Long> EVICT = RedisScript.of(
            "return redis.call('DEL', KEYS[1], KEYS[2])", Long.class);

    private final StringRedisTemplate redis;
    private final RedissonClient redisson;
    private final ObjectMapper mapper;
    private final SafeCacheProperties properties;
    private final CacheDependencyExecutor dependencies;

    public SafeCacheTemplate(StringRedisTemplate redis, RedissonClient redisson, ObjectMapper mapper,
                             SafeCacheProperties properties, CacheDependencyExecutor dependencies) {
        this.redis = redis;
        this.redisson = redisson;
        this.mapper = mapper;
        this.properties = properties;
        this.dependencies = dependencies;
    }

    public <T> T get(String key, Class<T> type, CacheLoader<T> loader) {
        return get(key, type, loader, error -> { throw error; });
    }

    public <T> T get(String key, Class<T> type, CacheLoader<T> loader,
                     Function<CacheUnavailableException, T> fallback) {
        return get(key, mapper.constructType(type), loader, fallback);
    }

    public <T> T get(String key, TypeReference<T> type, CacheLoader<T> loader,
                     Function<CacheUnavailableException, T> fallback) {
        return get(key, mapper.getTypeFactory().constructType(type), loader, fallback);
    }

    private <T> T get(String key, JavaType type, CacheLoader<T> loader,
                      Function<CacheUnavailableException, T> fallback) {
        Objects.requireNonNull(loader, "loader");
        Objects.requireNonNull(fallback, "fallback");
        Keys keys = keys(key);
        try {
            Entry<T> first = read(keys, type);
            if (first.hit()) {
                return first.value();
            }
            return load(keys, type, loader);
        } catch (CacheUnavailableException error) {
            log.warn("SafeCache fallback; keyHash={}, type={}", keys.hash(), rootType(error));
            return fallback.apply(error);
        }
    }

    private <T> Entry<T> read(Keys keys, JavaType type) {
        String encoded = dependencies.execute(CacheDependencyExecutor.REDIS_READ,
                () -> redis.opsForValue().get(keys.data()));
        if (encoded == null) {
            return new Entry<>(false, null);
        }
        if (NULL_VAL.equals(encoded)) {
            return new Entry<>(true, null);
        }
        try {
            if (!encoded.startsWith(JSON_PREFIX)
                    || encoded.getBytes(StandardCharsets.UTF_8).length > properties.maxValueBytes()) {
                throw new CacheUnavailableException("Invalid cache document");
            }
            T value = mapper.readValue(encoded.substring(JSON_PREFIX.length()), type);
            if (value == null) {
                throw new CacheUnavailableException("Unexpected JSON null in cache");
            }
            return new Entry<>(true, value);
        } catch (JsonProcessingException error) {
            throw new CacheUnavailableException("Cache document cannot be decoded", error);
        }
    }

    private <T> T load(Keys keys, JavaType type, CacheLoader<T> loader) {
        RLock lock = redisson.getLock(keys.lock());
        boolean acquired = false;
        long ownerId = Thread.currentThread().getId();
        String ownerField = redisson.getId() + ":" + ownerId;
        try {
            try {
                acquired = lock.tryLock(
                        properties.lockWait().toMillis(),
                        properties.lockLease().toMillis(),
                        TimeUnit.MILLISECONDS);
            } catch (org.redisson.client.RedisException error) {
                throw new CacheUnavailableException("Cache load lock unavailable", error);
            }
            if (!acquired) {
                Entry<T> latest = read(keys, type);
                if (latest.hit()) {
                    return latest.value();
                }
                throw new CacheUnavailableException("Cache load lock busy");
            }
            Entry<T> second = read(keys, type);
            if (second.hit()) {
                return second.value();
            }
            String generation = UUID.randomUUID().toString();
            Long started = dependencies.execute(CacheDependencyExecutor.REDIS_WRITE, () -> redis.execute(
                    BEGIN,
                    List.of(keys.lock(), keys.generation()),
                    ownerField, generation, Long.toString(properties.lockLease().toMillis())));
            if (!Long.valueOf(1).equals(started)) {
                throw new CacheUnavailableException("Cache load lock expired before loading");
            }
            T value = dependencies.execute(CacheDependencyExecutor.DATABASE, loader::load);
            String encoded = encode(value);
            Duration ttl = value == null ? properties.nullTtl() : jitteredTtl();
            Long written;
            try {
                written = dependencies.execute(CacheDependencyExecutor.REDIS_WRITE, () -> redis.execute(
                        FILL,
                        List.of(keys.lock(), keys.generation(), keys.data()),
                        ownerField, generation, encoded, Long.toString(ttl.toMillis())));
            } catch (CacheUnavailableException error) {
                log.warn("SafeCache refill unavailable; keyHash={}, type={}", keys.hash(), rootType(error));
                return value;
            }
            if (!Long.valueOf(1).equals(written)) {
                throw new CacheUnavailableException("Cache changed during load");
            }
            return value;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new CacheUnavailableException("Cache load interrupted", error);
        } finally {
            if (acquired) {
                unlock(lock, ownerId, keys.hash());
            }
        }
    }

    public void evict(String key) {
        Keys keys = keys(key);
        dependencies.execute(CacheDependencyExecutor.REDIS_WRITE,
                () -> redis.execute(EVICT, List.of(keys.data(), keys.generation())));
    }

    Duration jitteredTtl() {
        long offset = properties.jitter().toMillis();
        return properties.ttl().plusMillis(offset == 0 ? 0 : ThreadLocalRandom.current().nextLong(offset + 1));
    }

    private <T> String encode(T value) {
        if (value == null) {
            return NULL_VAL;
        }
        try {
            String encoded = JSON_PREFIX + mapper.writeValueAsString(value);
            if (encoded.getBytes(StandardCharsets.UTF_8).length > properties.maxValueBytes()) {
                throw new IllegalArgumentException("Cache value exceeds configured maximum bytes");
            }
            return encoded;
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Cache value cannot be encoded", error);
        }
    }

    private void unlock(RLock lock, long ownerId, String hash) {
        try {
            lock.unlockAsync(ownerId).get(properties.redis().timeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            log.warn("SafeCache unlock interrupted; keyHash={}", hash);
        } catch (Exception error) {
            log.warn("SafeCache unlock unavailable; keyHash={}, type={}", hash, rootType(error));
        }
    }

    Keys keys(String logicalKey) {
        if (logicalKey == null || logicalKey.isBlank() || logicalKey.length() > 512) {
            throw new IllegalArgumentException("Cache key must contain 1..512 nonblank characters");
        }
        try {
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(logicalKey.getBytes(StandardCharsets.UTF_8)));
            String prefix = properties.namespace() + ":{" + hash + "}";
            return new Keys(hash, prefix + ":data", prefix + ":lock", prefix + ":generation");
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }

    private static String rootType(Throwable error) {
        while (error.getCause() != null && error.getCause() != error) {
            error = error.getCause();
        }
        return error.getClass().getSimpleName();
    }

    private record Entry<T>(boolean hit, T value) { }

    record Keys(String hash, String data, String lock, String generation) { }
}
