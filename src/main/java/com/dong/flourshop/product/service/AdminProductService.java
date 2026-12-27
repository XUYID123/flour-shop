package com.dong.flourshop.product.service;

import com.dong.flourshop.common.auth.CustomerTierProvider;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.BizLog;
import com.dong.flourshop.product.cache.ProductCacheInvalidationOutbox;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 商家后台全量商品查询与 SKU 客户等级价维护服务（仅读写 product 域自有表）。
 */
@Service
public class AdminProductService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final Set<String> VALID_STATUSES = Set.of("OFF_SHELF", "ON_SALE");
    private static final long MIN_PRICE_FEN = 1L;
    private static final long MAX_PRICE_FEN = 10_000_000L;

    private final JdbcClient jdbc;
    private final SkuTierPriceRepository tierPrices;
    private final ProductCacheInvalidationOutbox invalidationOutbox;
    private final TransactionTemplate writes;

    public AdminProductService(JdbcClient jdbc,
                               SkuTierPriceRepository tierPrices,
                               ProductCacheInvalidationOutbox invalidationOutbox,
                               PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.tierPrices = tierPrices;
        this.invalidationOutbox = invalidationOutbox;
        this.writes = new TransactionTemplate(transactionManager);
        this.writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public long countOnSale() {
        return jdbc.sql("SELECT COUNT(*) FROM product_spu WHERE status = 'ON_SALE'")
                .query(Long.class)
                .single();
    }

    public AdminProductPage list(Long categoryId, String status, String keyword, int page, int size) {
        if (page < 1 || size < 1 || size > 50) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        String normalizedStatus = null;
        if (status != null && !status.isBlank()) {
            String candidate = status.trim().toUpperCase();
            if (!VALID_STATUSES.contains(candidate)) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR);
            }
            normalizedStatus = candidate;
        }
        String search = (keyword == null || keyword.isBlank()) ? null : keyword.strip();
        if (search != null && search.length() > 50) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (categoryId != null) {
            where.append(" AND p.category_id = :categoryId");
        }
        if (normalizedStatus != null) {
            where.append(" AND p.status = :status");
        }
        if (search != null) {
            where.append(" AND (LOCATE(:kw, p.name) > 0 OR LOCATE(:kw, p.brand) > 0)");
        }

        var countSpec = jdbc.sql("SELECT COUNT(*) FROM product_spu p" + where);
        if (categoryId != null) {
            countSpec = countSpec.param("categoryId", categoryId);
        }
        if (normalizedStatus != null) {
            countSpec = countSpec.param("status", normalizedStatus);
        }
        if (search != null) {
            countSpec = countSpec.param("kw", search);
        }
        long total = countSpec.query(Long.class).single();

        int offset = (page - 1) * size;
        var listSpec = jdbc.sql("""
                SELECT p.id, p.category_id, c.name AS category_name, p.name, p.brand, p.gluten_type,
                       p.shelf_life_days, p.image_url, p.status, p.version, p.updated_at,
                       (SELECT COUNT(*) FROM product_sku s WHERE s.product_id = p.id) AS sku_count,
                       (SELECT MIN(s.price_fen) FROM product_sku s WHERE s.product_id = p.id AND s.enabled = 1) AS min_price_fen
                FROM product_spu p
                JOIN category c ON c.id = p.category_id
                """ + where + " ORDER BY p.id DESC LIMIT :limit OFFSET :offset")
                .param("limit", size)
                .param("offset", offset);
        if (categoryId != null) {
            listSpec = listSpec.param("categoryId", categoryId);
        }
        if (normalizedStatus != null) {
            listSpec = listSpec.param("status", normalizedStatus);
        }
        if (search != null) {
            listSpec = listSpec.param("kw", search);
        }

        List<AdminProductSummary> items = listSpec.query((rs, i) -> {
            Timestamp updated = rs.getTimestamp("updated_at");
            long minPrice = rs.getLong("min_price_fen");
            Long minPriceFen = rs.wasNull() ? null : minPrice;
            return new AdminProductSummary(
                    Long.toString(rs.getLong("id")),
                    Long.toString(rs.getLong("category_id")),
                    rs.getString("category_name"),
                    rs.getString("name"),
                    rs.getString("brand"),
                    rs.getString("gluten_type"),
                    rs.getInt("shelf_life_days"),
                    rs.getString("image_url"),
                    rs.getString("status"),
                    rs.getLong("version"),
                    rs.getInt("sku_count"),
                    minPriceFen,
                    updated == null ? null : OffsetDateTime.ofInstant(updated.toInstant(), BUSINESS_ZONE));
        }).list();

        return new AdminProductPage(items, page, size, total);
    }

    public AdminProductDetail detail(long productId) {
        var spu = jdbc.sql("""
                SELECT p.id, p.category_id, c.name AS category_name, p.name, p.brand, p.gluten_type,
                       p.usage_text, p.ingredients, p.storage, p.shelf_life_days, p.image_url,
                       p.status, p.version, p.updated_at
                FROM product_spu p
                JOIN category c ON c.id = p.category_id
                WHERE p.id = ?
                """)
                .param(productId)
                .query((rs, i) -> {
                    Timestamp updated = rs.getTimestamp("updated_at");
                    return new SpuRow(
                            rs.getLong("id"), rs.getLong("category_id"), rs.getString("category_name"),
                            rs.getString("name"), rs.getString("brand"), rs.getString("gluten_type"),
                            rs.getString("usage_text"), rs.getString("ingredients"), rs.getString("storage"),
                            rs.getInt("shelf_life_days"), rs.getString("image_url"), rs.getString("status"),
                            rs.getLong("version"),
                            updated == null ? null : OffsetDateTime.ofInstant(updated.toInstant(), BUSINESS_ZONE));
                })
                .optional()
                .orElseThrow(() -> new BusinessException(ErrorCode.PRODUCT_NOT_FOUND));

        List<SkuRow> rawSkus = jdbc.sql("""
                SELECT id, product_id, sku_code, spec_name, weight_gram, price_fen, enabled, version
                FROM product_sku
                WHERE product_id = ?
                ORDER BY id
                """)
                .param(productId)
                .query((rs, i) -> new SkuRow(
                        rs.getLong("id"), rs.getLong("product_id"), rs.getString("sku_code"),
                        rs.getString("spec_name"), rs.getLong("weight_gram"), rs.getLong("price_fen"),
                        rs.getBoolean("enabled"), rs.getLong("version")))
                .list();

        List<Long> skuIds = rawSkus.stream().map(SkuRow::id).toList();
        Map<Long, Map<String, Long>> allTierPrices = tierPrices.findAllBySkuIds(skuIds);

        List<AdminSkuItem> skus = rawSkus.stream()
                .map(s -> new AdminSkuItem(
                        Long.toString(s.id()),
                        Long.toString(s.productId()),
                        s.skuCode(),
                        s.specName(),
                        s.weightGram(),
                        s.priceFen(),
                        s.enabled(),
                        s.version(),
                        allTierPrices.getOrDefault(s.id(), Map.of())))
                .toList();

        return new AdminProductDetail(
                Long.toString(spu.id()), Long.toString(spu.categoryId()), spu.categoryName(),
                spu.name(), spu.brand(), spu.glutenType(), spu.usageText(), spu.ingredients(),
                spu.storage(), spu.shelfLifeDays(), spu.imageUrl(), spu.status(), spu.version(),
                spu.updatedAt(), skus);
    }

    @BizLog(action = "SKU_TIER_PRICE_UPDATE", bizId = "#p0")
    public Map<String, Long> updateSkuTierPrices(long skuId, Map<String, Long> prices) {
        if (skuId <= 0 || prices == null || prices.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        Map<String, Long> normalized = new LinkedHashMap<>();
        for (var entry : prices.entrySet()) {
            String key = entry.getKey() == null ? "" : entry.getKey().trim().toUpperCase();
            if (!CustomerTierProvider.VALID_TIERS.contains(key)) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "无效的客户等级：" + entry.getKey());
            }
            Long value = entry.getValue();
            if (value != null && (value < MIN_PRICE_FEN || value > MAX_PRICE_FEN)) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "等级价必须介于 1 和 10000000 分之间");
            }
            normalized.put(key, value);
        }

        return writes.execute(status -> {
            Long productId = jdbc.sql("SELECT product_id FROM product_sku WHERE id = ? FOR UPDATE")
                    .param(skuId)
                    .query(Long.class)
                    .optional()
                    .orElseThrow(() -> new BusinessException(ErrorCode.SKU_NOT_FOUND));

            for (var entry : normalized.entrySet()) {
                if (entry.getValue() == null) {
                    tierPrices.deletePrice(skuId, entry.getKey());
                } else {
                    tierPrices.upsertPrice(skuId, entry.getKey(), entry.getValue());
                }
            }
            jdbc.sql("UPDATE product_sku SET version = version + 1 WHERE id = ?")
                    .param(skuId)
                    .update();
            // Evicts base key + ANON/RETAIL/VIP/WHOLESALE keys in the same Redis hash slot.
            invalidationOutbox.enqueue(productId, ProductCacheInvalidationOutbox.Type.SKU_CHANGE);
            return tierPrices.findAllBySkuIds(List.of(skuId)).getOrDefault(skuId, Map.of());
        });
    }

    private record SpuRow(long id, long categoryId, String categoryName, String name, String brand,
                          String glutenType, String usageText, String ingredients, String storage,
                          int shelfLifeDays, String imageUrl, String status, long version,
                          OffsetDateTime updatedAt) { }

    private record SkuRow(long id, long productId, String skuCode, String specName,
                          long weightGram, long priceFen, boolean enabled, long version) { }

    public record AdminProductSummary(String productId, String categoryId, String categoryName, String name,
                                      String brand, String glutenType, int shelfLifeDays, String imageUrl,
                                      String status, long version, int skuCount, Long minPriceFen,
                                      OffsetDateTime updatedAt) { }

    public record AdminProductPage(List<AdminProductSummary> items, int page, int size, long total) { }

    public record AdminSkuItem(String skuId, String productId, String skuCode, String specName,
                               long weightGram, long priceFen, boolean enabled, long version,
                               Map<String, Long> tierPrices) { }

    public record AdminProductDetail(String productId, String categoryId, String categoryName, String name,
                                     String brand, String glutenType, String usageText, String ingredients,
                                     String storage, int shelfLifeDays, String imageUrl, String status,
                                     long version, OffsetDateTime updatedAt, List<AdminSkuItem> skus) { }
}
