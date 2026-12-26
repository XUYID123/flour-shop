package com.dong.flourshop.product.cache;

import com.dong.flourshop.product.vo.ProductCreatedVO;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/**
 * 公开商品详情 Cache-Aside：支持按客户等级隔离缓存键，短空缓存防穿透、随机抖动 TTL 防雪崩，Redis 故障有界降级回源 MySQL。
 */
@Component
public class ProductDetailCache {
    private static final Logger log = LoggerFactory.getLogger(ProductDetailCache.class);
    static final String NULL_VALUE = "__NULL__";
    static final Duration NULL_TTL = Duration.ofMinutes(3);
    static final Duration DETAIL_TTL = Duration.ofMinutes(60);

    private final StringRedisTemplate redis;
    private final ObjectMapper json;

    @org.springframework.beans.factory.annotation.Autowired
    public ProductDetailCache(ObjectProvider<StringRedisTemplate> redisProvider, ObjectMapper json) {
        this(redisProvider.getIfAvailable(), json);
    }

    public ProductDetailCache(StringRedisTemplate redis, ObjectMapper json) {
        this.redis = redis;
        this.json = json;
    }

    public ProductCreatedVO getOrLoad(long productId, Supplier<ProductCreatedVO> loadFromDatabase) {
        return getOrLoadByKey(ProductCacheKeys.detail(productId), productId, loadFromDatabase);
    }

    public ProductCreatedVO getOrLoad(long productId, String tierKey, Supplier<ProductCreatedVO> loadFromDatabase) {
        return getOrLoadByKey(ProductCacheKeys.detail(productId, tierKey), productId, loadFromDatabase);
    }

    private ProductCreatedVO getOrLoadByKey(String key, long productId, Supplier<ProductCreatedVO> loadFromDatabase) {
        if (redis == null) {
            return loadFromDatabase.get();
        }
        String stored;
        try {
            stored = redis.opsForValue().get(key);
        } catch (RuntimeException failure) {
            warnFallback(productId, "get", failure);
            return loadFromDatabase.get();
        }

        if (NULL_VALUE.equals(stored)) {
            return null;
        }
        if (stored != null) {
            try {
                ProductCreatedVO detail = json.readValue(stored, ProductCreatedVO.class);
                if (detail == null || !Long.toString(productId).equals(detail.productId())
                        || !"ON_SALE".equals(detail.status()) || detail.skus() == null) {
                    throw new IllegalArgumentException("Invalid cached product detail");
                }
                return detail;
            } catch (JsonProcessingException | RuntimeException failure) {
                warnFallback(productId, "decode", failure);
            }
        }

        ProductCreatedVO detail = loadFromDatabase.get();
        write(key, productId, detail);
        return detail;
    }

    private void write(String key, long productId, ProductCreatedVO detail) {
        try {
            String value = detail == null ? NULL_VALUE : json.writeValueAsString(detail);
            Duration ttl = detail == null
                    ? NULL_TTL
                    : DETAIL_TTL.plusSeconds(ThreadLocalRandom.current().nextInt(601));
            redis.opsForValue().set(key, value, ttl);
        } catch (JsonProcessingException | RuntimeException failure) {
            warnFallback(productId, "set", failure);
        }
    }

    private void warnFallback(long productId, String operation, Exception failure) {
        log.warn("event=PRODUCT_CACHE_FALLBACK productId={} operation={} errorType={}",
                productId, operation, failure.getClass().getSimpleName());
    }
}
