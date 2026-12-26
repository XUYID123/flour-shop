package com.dong.flourshop.product.cache;

import com.dong.flourshop.common.auth.CustomerTierProvider;

import java.util.List;

/**
 * 商品详情缓存键契约（花括号 Hash Tag 对齐 Redis Cluster 槽位，按客户等级物理隔离防串缓存）。
 */
public final class ProductCacheKeys {
    private ProductCacheKeys() { }

    public static String detail(long productId) {
        return "product:detail:{" + productId + "}";
    }

    public static String detail(long productId, String tierKey) {
        String safe = (tierKey == null || tierKey.isBlank()) ? CustomerTierProvider.ANONYMOUS : tierKey;
        return "product:detail:{" + productId + "}:" + safe;
    }

    /**
     * 失效商品详情时同步删除基础键与全部等级分片键（同一 Hash Slot）。
     */
    public static List<String> allKeysFor(String baseKey) {
        return List.of(
                baseKey,
                baseKey + ":" + CustomerTierProvider.ANONYMOUS,
                baseKey + ":" + CustomerTierProvider.RETAIL,
                baseKey + ":" + CustomerTierProvider.VIP,
                baseKey + ":" + CustomerTierProvider.WHOLESALE
        );
    }
}
