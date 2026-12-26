package com.dong.flourshop.order.order;

import com.dong.flourshop.cart.service.CartDeductionService;
import com.dong.flourshop.common.checkout.CartDeduction;
import com.dong.flourshop.common.checkout.PurchaseItems;
import com.dong.flourshop.common.trace.TraceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/**
 * 扫描并执行预占成功后的购物车扣减待办（单体内直接调用 cart.CartDeductionService）。
 */
@Component
public class OrderCartCleanup {
    private static final Logger log = LoggerFactory.getLogger(OrderCartCleanup.class);
    private final OrderStore orders;
    private final CartDeductionService cartDeduction;
    private final TransactionTemplate transactions;

    public OrderCartCleanup(OrderStore orders, CartDeductionService cartDeduction,
                            PlatformTransactionManager manager) {
        this.orders = orders;
        this.cartDeduction = cartDeduction;
        this.transactions = new TransactionTemplate(manager);
    }

    @Scheduled(fixedDelay = 2000)
    public void runPending() {
        for (int i = 0; i < 4; i++) {
            OrderStore.CartCleanupTask task;
            try {
                task = transactions.execute(status -> orders.lockPendingCartCleanup());
            } catch (RuntimeException failure) {
                log.warn("event=ORDER_CART_CLEANUP_SCAN_FAILED errorType={}", failure.getClass().getSimpleName());
                return;
            }
            if (task == null) {
                return;
            }
            String trace = TraceContext.isValid(task.traceId()) ? task.traceId() : TraceContext.newId();
            try (var scope = TraceContext.open(trace)) {
                var order = orders.forResult(task.orderNo());
                if (order == null) {
                    orders.completeCartCleanup(task.orderNo());
                    continue;
                }
                var items = orders.items(order.itemSnapshot()).stream()
                        .map(line -> new PurchaseItems.Item(line.product().skuId(), line.quantity()))
                        .toList();
                var cmd = new CartDeduction(UUID.fromString(task.orderNo()), Long.toString(order.userId()), items);
                cartDeduction.apply(cmd);
                orders.completeCartCleanup(task.orderNo());
            } catch (RuntimeException failure) {
                orders.deferCartCleanup(task.orderNo(), trace);
                log.warn("event=ORDER_CART_CLEANUP_RETRY orderNo={} errorType={}",
                        task.orderNo(), failure.getClass().getSimpleName());
            }
        }
    }
}
