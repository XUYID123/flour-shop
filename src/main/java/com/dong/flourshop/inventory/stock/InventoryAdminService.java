package com.dong.flourshop.inventory.stock;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

/**
 * 商家后台库存汇总与 FEFO 批次临期预警查询服务（仅访问 inventory 域自有表）。
 */
@Service
public class InventoryAdminService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final Set<String> VALID_QUALITY = Set.of("SELLABLE", "BLOCKED");
    private final JdbcClient jdbc;

    public InventoryAdminService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<SkuStockSummary> listSkuStocks(Long skuId) {
        StringBuilder sql = new StringBuilder("""
                SELECT sku_id, warehouse_id, available, reserved, committed, unavailable, version, updated_at
                FROM sku_stock
                WHERE 1=1
                """);
        if (skuId != null) {
            sql.append(" AND sku_id = :skuId");
        }
        sql.append(" ORDER BY sku_id, warehouse_id");
        var spec = jdbc.sql(sql.toString());
        if (skuId != null) {
            spec = spec.param("skuId", skuId);
        }
        return spec.query((rs, i) -> {
            Timestamp updated = rs.getTimestamp("updated_at");
            return new SkuStockSummary(
                    Long.toString(rs.getLong("sku_id")),
                    rs.getString("warehouse_id"),
                    rs.getLong("available"),
                    rs.getLong("reserved"),
                    rs.getLong("committed"),
                    rs.getLong("unavailable"),
                    rs.getLong("version"),
                    updated == null ? null : OffsetDateTime.ofInstant(updated.toInstant(), BUSINESS_ZONE));
        }).list();
    }

    public List<BatchView> listBatches(Long skuId, String qualityStatus, Integer expiringWithinDays, boolean expiredOnly) {
        String normalizedQuality = null;
        if (qualityStatus != null && !qualityStatus.isBlank()) {
            String candidate = qualityStatus.trim().toUpperCase();
            if (!VALID_QUALITY.contains(candidate)) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR);
            }
            normalizedQuality = candidate;
        }
        if (expiringWithinDays != null && (expiringWithinDays < 0 || expiringWithinDays > 365)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        LocalDate today = LocalDate.now(BUSINESS_ZONE);
        StringBuilder sql = new StringBuilder("""
                SELECT batch_id, sku_id, warehouse_id, batch_no, manufactured_on, expires_on,
                       quality_status, initial_quantity, available, reserved, committed, unavailable, version
                FROM stock_batch
                WHERE 1=1
                """);
        if (skuId != null) {
            sql.append(" AND sku_id = :skuId");
        }
        if (normalizedQuality != null) {
            sql.append(" AND quality_status = :quality");
        }
        if (expiredOnly) {
            sql.append(" AND expires_on <= :today AND (available > 0 OR reserved > 0)");
        } else if (expiringWithinDays != null) {
            sql.append(" AND expires_on <= :deadline AND (available > 0 OR reserved > 0)");
        }
        sql.append(" ORDER BY expires_on ASC, batch_id ASC LIMIT 200");

        var spec = jdbc.sql(sql.toString());
        if (skuId != null) {
            spec = spec.param("skuId", skuId);
        }
        if (normalizedQuality != null) {
            spec = spec.param("quality", normalizedQuality);
        }
        if (expiredOnly) {
            spec = spec.param("today", today);
        } else if (expiringWithinDays != null) {
            spec = spec.param("deadline", today.plusDays(expiringWithinDays));
        }

        return spec.query((rs, i) -> {
            LocalDate expiresOn = rs.getDate("expires_on").toLocalDate();
            long daysLeft = ChronoUnit.DAYS.between(today, expiresOn);
            return new BatchView(
                    Long.toString(rs.getLong("batch_id")),
                    Long.toString(rs.getLong("sku_id")),
                    rs.getString("warehouse_id"),
                    rs.getString("batch_no"),
                    rs.getDate("manufactured_on").toLocalDate(),
                    expiresOn,
                    daysLeft,
                    rs.getString("quality_status"),
                    rs.getInt("initial_quantity"),
                    rs.getLong("available"),
                    rs.getLong("reserved"),
                    rs.getLong("committed"),
                    rs.getLong("unavailable"),
                    rs.getLong("version"));
        }).list();
    }

    /**
     * 供经营概览调用：统计指定天数内即将到期（含已到期）且仍有库存的批次数。
     */
    public long countExpiringBatches(int withinDays) {
        LocalDate deadline = LocalDate.now(BUSINESS_ZONE).plusDays(Math.max(0, withinDays));
        return jdbc.sql("""
                SELECT COUNT(*)
                FROM stock_batch
                WHERE expires_on <= ? AND (available > 0 OR reserved > 0)
                """)
                .param(deadline)
                .query(Long.class)
                .single();
    }

    public record SkuStockSummary(String skuId, String warehouseId, long available, long reserved,
                                  long committed, long unavailable, long version, OffsetDateTime updatedAt) { }

    public record BatchView(String batchId, String skuId, String warehouseId, String batchNo,
                            LocalDate manufacturedOn, LocalDate expiresOn, long daysToExpire,
                            String qualityStatus, int initialQuantity, long available, long reserved,
                            long committed, long unavailable, long version) { }
}
