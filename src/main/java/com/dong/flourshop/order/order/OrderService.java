package com.dong.flourshop.order.order;

import com.dong.flourshop.common.checkout.PurchaseItems;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.BizLog;
import com.dong.flourshop.common.trace.TraceContext;
import com.dong.flourshop.infrastructure.messaging.JdbcMessageOutbox;
import com.dong.flourshop.infrastructure.messaging.TradeEvents;
import com.dong.flourshop.inventory.reservation.ReservationCommands;
import com.dong.flourshop.inventory.reservation.ReservationViews;
import com.dong.flourshop.order.checkout.CheckoutQuoteService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 订单创建与查询核心服务：支持同步本地 FEFO 预占（syncReserveEnabled=true）与 RocketMQ 异步预占双模式。
 */
@Service
public class OrderService {
    private static final Logger log = LoggerFactory.getLogger(OrderService.class);
    private static final Set<String> STATUSES = Set.of(
            "PREPARING", "UNPAID", "AWAITING_OFFLINE_CONFIRM", "CLOSING", "PAID", "SHIPPED", "COMPLETED", "CLOSED", "FAILED");
    private static final Set<String> REJECTION_CODES = Set.of("STOCK_NOT_ENOUGH", "BATCH_UNAVAILABLE");

    private final OrderStore store;
    private final CheckoutQuoteService checkout;
    private final JdbcMessageOutbox outbox;
    private final TradeEvents events;
    private final ReservationCommands inventoryCommands;
    private final OrderPaymentLifecycle paymentLifecycle;
    private final ObjectProvider<SeckillOrderCompensator> seckillCompensator;
    private final boolean syncReserveEnabled;
    private final TransactionTemplate writes;

    public OrderService(OrderStore store,
                        CheckoutQuoteService checkout,
                        JdbcMessageOutbox outbox,
                        TradeEvents events,
                        ReservationCommands inventoryCommands,
                        OrderPaymentLifecycle paymentLifecycle,
                        ObjectProvider<SeckillOrderCompensator> seckillCompensator,
                        PlatformTransactionManager transactions,
                        @Value("${flour.trade.sync-reserve-enabled:false}") boolean syncReserveEnabled) {
        this.store = store;
        this.checkout = checkout;
        this.outbox = outbox;
        this.events = events;
        this.inventoryCommands = inventoryCommands;
        this.paymentLifecycle = paymentLifecycle;
        this.seckillCompensator = seckillCompensator;
        this.syncReserveEnabled = syncReserveEnabled;
        this.writes = new TransactionTemplate(transactions);
        this.writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public boolean syncReserveEnabled() {
        return syncReserveEnabled;
    }

    @BizLog(action = "ORDER_CREATE", bizId = "#result.orderNo")
    public OrderView create(long userId, String key, String quoteId) {
        if (!TradeEvents.validOrderNo(quoteId)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        String hash = sha256(quoteId);
        var previous = replay(userId, key, hash);
        if (previous != null) {
            return previous;
        }

        final String checkedVersion;
        final List<TradeEvents.Item> items;
        try {
            var quote = database(() -> store.quote(userId, quoteId, false));
            validateQuote(quote);
            var snapshots = store.items(quote.itemSnapshot());
            var requested = snapshots.stream()
                    .map(item -> new PurchaseItems.Item(item.product().skuId(), item.quantity())).toList();
            checkedVersion = checkout.currentVersion(userId, quote.addressId(), requested);
            items = requested.stream().map(item -> new TradeEvents.Item(item.skuId(), item.quantity())).toList();
        } catch (BusinessException failure) {
            var concurrent = replay(userId, key, hash);
            if (concurrent != null) {
                return concurrent;
            }
            throw failure;
        }

        var created = database(() -> writes.execute(status -> {
            store.lockQuota(userId);
            var concurrent = replay(userId, key, hash);
            if (concurrent != null) {
                return new CreatedOrder(concurrent, false, null);
            }
            var quote = store.quote(userId, quoteId, true);
            validateQuote(quote);
            if (!quote.hash().equals(checkedVersion)) {
                throw new BusinessException(ErrorCode.PRICE_CHANGED);
            }
            if (!store.takeQuota(userId)) {
                throw new BusinessException(ErrorCode.ORDER_LIMIT_EXCEEDED);
            }
            String number = UUID.randomUUID().toString();
            store.create(number, userId, key, hash, quote);
            if (!syncReserveEnabled) {
                var command = new TradeEvents.Reserve(number, TradeEvents.WAREHOUSE, items,
                        TradeEvents.requestHash(TradeEvents.WAREHOUSE, items));
                outbox.enqueue(TradeEvents.COMMAND_TOPIC, TradeEvents.RESERVE, number,
                        events.encode(TradeEvents.RESERVE, number, MDC.get(TraceContext.MDC_KEY), command));
            }
            return new CreatedOrder(store.detail(userId, number).view(), true, store.items(quote.itemSnapshot()));
        }));
        if (!syncReserveEnabled || !created.newlyCreated()) {
            return created.view();
        }
        return reserveSynchronously(userId, created.view().orderNo(), created.items(), items,
                MDC.get(TraceContext.MDC_KEY), false);
    }

    public OrderView reserveSeckillSynchronously(long userId, String orderNo, List<OrderStore.QuotedItem> quotedItems,
                                                 List<TradeEvents.Item> items, String trace) {
        return reserveSynchronously(userId, orderNo, quotedItems, items, trace, true);
    }

    private OrderView reserveSynchronously(long userId, String orderNo, List<OrderStore.QuotedItem> quotedItems,
                                           List<TradeEvents.Item> items, String trace, boolean seckillOrder) {
        String requestHash = TradeEvents.requestHash(TradeEvents.WAREHOUSE, items);
        var requestItems = items.stream()
                .map(i -> new ReservationViews.ReserveItem(i.skuId(), i.quantity()))
                .toList();
        var request = new ReservationViews.ReserveRequest(orderNo, TradeEvents.WAREHOUSE, requestItems, requestHash);
        try {
            var result = inventoryCommands.reserveSync(request);
            if (result == null || !orderNo.equals(result.orderNo())) {
                throw new IllegalStateException("Unexpected sync reserve response");
            }
            switch (result.reservationState()) {
                case "RESERVED" -> {
                    var batches = result.allocations() == null ? List.<TradeEvents.Batch>of()
                            : result.allocations().stream()
                                    .map(b -> new TradeEvents.Batch(b.skuId(), b.batchId(), b.batchNo(), b.quantity()))
                                    .toList();
                    OrderReservationResults.verifyBatches(quotedItems, batches);
                    database(() -> {
                        writes.executeWithoutResult(status -> {
                            if (store.markReserved(orderNo) && !seckillOrder) {
                                store.queueCartCleanup(orderNo, trace);
                            }
                        });
                        return null;
                    });
                }
                case "REJECTED" -> {
                    String failureCode = result.failureCode();
                    if (failureCode == null || !REJECTION_CODES.contains(failureCode)) {
                        throw new IllegalStateException("Invalid rejection code");
                    }
                    database(() -> {
                        writes.executeWithoutResult(status -> {
                            if (store.markFailed(orderNo, "REJECTED", failureCode)) {
                                store.returnQuota(userId);
                                if (seckillOrder) {
                                    notifySeckillFailure(orderNo, failureCode);
                                }
                            }
                        });
                        return null;
                    });
                }
                case "RELEASED" -> database(() -> {
                    writes.executeWithoutResult(status -> {
                        if (store.markReleasedBeforePayment(orderNo)) {
                            store.returnQuota(userId);
                            if (seckillOrder) {
                                notifySeckillFailure(orderNo, "RESERVATION_RELEASED");
                            }
                        }
                    });
                    return null;
                });
                default -> throw new IllegalStateException("Unexpected reservation state: " + result.reservationState());
            }
        } catch (RuntimeException failure) {
            log.warn("event=ORDER_SYNC_RESERVE_FALLBACK orderNo={} errorType={}",
                    orderNo, failure.getClass().getSimpleName());
            paymentLifecycle.timeoutPreparing(orderNo, "RESERVE_TIMEOUT");
        }
        return database(() -> store.detail(userId, orderNo).view());
    }

    private void notifySeckillFailure(String orderNo, String failureCode) {
        var compensator = seckillCompensator.getIfAvailable();
        if (compensator == null) {
            return;
        }
        compensator.markOrderTerminalInTx(orderNo, "FAILED", failureCode);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    compensator.compensateAfterCommit(orderNo);
                }
            });
        }
    }

    public OrderView detail(long userId, String orderNo) {
        if (!TradeEvents.validOrderNo(orderNo)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        var found = database(() -> store.detail(userId, orderNo));
        if (found == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        return found.view();
    }

    public Page list(long userId, String status, String cursorToken, String size) {
        return page(userId, userId, status, null, status, cursorToken, size);
    }

    public Page adminList(long actorId, String status, String orderNo, String cursorToken, String size) {
        if (orderNo != null && !TradeEvents.validOrderNo(orderNo)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        String filter = (status == null ? "-" : status) + "/" + (orderNo == null ? "" : orderNo);
        return page(null, -actorId, status, orderNo, filter, cursorToken, size);
    }

    private Page page(Long userId, long cursorScope, String status, String orderNo, String filter,
                      String cursorToken, String size) {
        if (status != null && !STATUSES.contains(status)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        if (size != null && !size.matches("([1-9]|[1-4][0-9]|50)")) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        int limit = size == null ? 20 : Integer.parseInt(size);
        OrderCursor cursor = OrderCursor.parse(cursorToken, cursorScope, filter);
        var rows = database(() -> store.list(userId, status, orderNo, cursor, limit + 1));
        if (rows.size() <= limit) {
            return new Page(rows.stream().map(OrderStore.Stored::view).toList(), null, false);
        }
        var last = rows.get(limit - 1);
        String next = new OrderCursor(last.view().createdAt().toInstant(), last.id()).encode(cursorScope, filter);
        return new Page(rows.subList(0, limit).stream().map(OrderStore.Stored::view).toList(), next, true);
    }

    private OrderView replay(long userId, String key, String hash) {
        var found = database(() -> store.replay(userId, key));
        if (found == null) {
            return null;
        }
        if (!hash.equals(found.hash())) {
            throw new BusinessException(ErrorCode.IDEMPOTENCY_CONFLICT);
        }
        return found.view();
    }

    private static void validateQuote(OrderStore.Quote quote) {
        if (quote == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        if (quote.consumedOrderNo() != null) {
            throw new BusinessException(ErrorCode.QUOTE_USED);
        }
        if (quote.expired()) {
            throw new BusinessException(ErrorCode.QUOTE_EXPIRED);
        }
    }

    static <T> T database(Supplier<T> action) {
        try {
            return action.get();
        } catch (TransientDataAccessException | DataAccessResourceFailureException
                 | RecoverableDataAccessException | CannotCreateTransactionException failure) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, failure);
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }

    private record CreatedOrder(OrderView view, boolean newlyCreated, List<OrderStore.QuotedItem> items) { }

    public record Page(List<OrderView> items, String nextCursor, boolean hasMore) { }
}
