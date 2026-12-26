package com.dong.flourshop.product.service;

import com.dong.flourshop.common.auth.CustomerTierProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * SKU 客户等级报价查询仓储（仅读写 product 域自有表 sku_tier_price）。
 */
@Repository
public class SkuTierPriceRepository {
    private final JdbcClient jdbc;

    public SkuTierPriceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Map<Long, Long> findPrices(List<Long> skuIds, String tierCode) {
        if (skuIds == null || skuIds.isEmpty() || tierCode == null || tierCode.isBlank()) {
            return Map.of();
        }
        String normalized = CustomerTierProvider.normalize(tierCode);
        Map<Long, Long> prices = new HashMap<>();
        jdbc.sql("""
                SELECT sku_id, price_fen
                FROM sku_tier_price
                WHERE tier_code = :tierCode AND sku_id IN (:skuIds)
                """)
                .param("tierCode", normalized)
                .param("skuIds", skuIds)
                .query((rs, row) -> {
                    prices.put(rs.getLong("sku_id"), rs.getLong("price_fen"));
                    return null;
                })
                .list();
        return prices;
    }
}
