package com.dong.flourshop.order.order;

import com.dong.flourshop.inventory.stock.InventoryAdminService;
import com.dong.flourshop.product.service.AdminProductService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * 商家经营概览聚合服务：
 * - 仅直接查询 order 域自有表 order_main；
 * - 跨域指标通过 inventory / product 公开 Service 调用（零跨包直查表、零循环依赖）。
 */
@Service
public class AdminDashboardService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private final JdbcClient jdbc;
    private final InventoryAdminService inventoryAdmin;
    private final AdminProductService productAdmin;

    public AdminDashboardService(JdbcClient jdbc,
                                 InventoryAdminService inventoryAdmin,
                                 AdminProductService productAdmin) {
        this.jdbc = jdbc;
        this.inventoryAdmin = inventoryAdmin;
        this.productAdmin = productAdmin;
    }

    public Summary summary() {
        long awaitingOffline = countByStatus("AWAITING_OFFLINE_CONFIRM");
        long unpaid = countByStatus("UNPAID");
        long pendingShipment = jdbc.sql("""
                SELECT COUNT(*) FROM order_main
                WHERE order_status = 'PAID' AND inventory_status = 'CONFIRMED'
                """).query(Long.class).single();

        LocalDate today = LocalDate.now(BUSINESS_ZONE);
        Timestamp todayStart = Timestamp.from(today.atStartOfDay(BUSINESS_ZONE).toInstant());
        Timestamp monthStart = Timestamp.from(today.withDayOfMonth(1).atStartOfDay(BUSINESS_ZONE).toInstant());

        PaidStats todayStats = paidStatsSince(todayStart);
        PaidStats monthStats = paidStatsSince(monthStart);

        long expiring30d = inventoryAdmin.countExpiringBatches(30);
        long onSaleProducts = productAdmin.countOnSale();

        return new Summary(
                awaitingOffline,
                pendingShipment,
                unpaid,
                expiring30d,
                onSaleProducts,
                todayStats.count(),
                todayStats.amountFen(),
                monthStats.count(),
                monthStats.amountFen());
    }

    private long countByStatus(String status) {
        return jdbc.sql("SELECT COUNT(*) FROM order_main WHERE order_status = ?")
                .param(status)
                .query(Long.class)
                .single();
    }

    private PaidStats paidStatsSince(Timestamp since) {
        return jdbc.sql("""
                SELECT COUNT(*) AS cnt, COALESCE(SUM(payable_amount_fen), 0) AS amt
                FROM order_main
                WHERE paid_at >= ? AND order_status IN ('PAID', 'SHIPPED', 'COMPLETED')
                """)
                .param(since)
                .query((rs, i) -> new PaidStats(rs.getLong("cnt"), rs.getLong("amt")))
                .single();
    }

    private record PaidStats(long count, long amountFen) { }

    public record Summary(long awaitingOfflineConfirmCount,
                          long pendingShipmentCount,
                          long unpaidCount,
                          long expiringBatchCount30d,
                          long onSaleProductCount,
                          long todayPaidOrderCount,
                          long todayPaidAmountFen,
                          long monthPaidOrderCount,
                          long monthPaidAmountFen) { }
}
