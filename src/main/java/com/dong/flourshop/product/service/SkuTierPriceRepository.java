package com.dong.flourshop.product.service;

import com.dong.flourshop.common.auth.CustomerTierProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SKU 客户等级报价查询与维护仓储（仅读写 product 域自有表 sku_tier_price）。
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

    public Map<Long, Map<String, Long>> findAllBySkuIds(List<Long> skuIds) {
        if (skuIds == null || skuIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, Map<String, Long>> result = new HashMap<>();
        jdbc.sql("""
                SELECT sku_id, tier_code, price_fen
                FROM sku_tier_price
                WHERE sku_id IN (:skuIds)
                ORDER BY sku_id, tier_code
                """)
                .param("skuIds", skuIds)
                .query((rs, row) -> {
                    result.computeIfAbsent(rs.getLong("sku_id"), k -> new LinkedHashMap<>())
                            .put(rs.getString("tier_code"), rs.getLong("price_fen"));
                    return null;
                })
                .list();
        return result;
    }

    public void upsertPrice(long skuId, String tierCode, long priceFen) {
        jdbc.sql("""
                INSERT INTO sku_tier_price(sku_id, tier_code, price_fen)
                VALUES (:skuId, :tierCode, :priceFen)
                ON DUPLICATE KEY UPDATE price_fen = VALUES(price_fen), updated_at = CURRENT_TIMESTAMP(3)
                """)
                .param("skuId", skuId)
                .param("tierCode", tierCode)
                .param("priceFen", priceFen)
                .update();
    }

    public void deletePrice(long skuId, String tierCode) {
        jdbc.sql("DELETE FROM sku_tier_price WHERE sku_id = :skuId AND tier_code = :tierCode")
                .param("skuId", skuId)
                .param("tierCode", tierCode)
                .update();
    }
}
