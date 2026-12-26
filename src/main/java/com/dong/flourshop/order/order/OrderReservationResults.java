package com.dong.flourshop.order.order;

import com.dong.flourshop.common.trace.TraceContext;
import com.dong.flourshop.infrastructure.messaging.JdbcMessageInbox;
import com.dong.flourshop.infrastructure.messaging.MessageEvent;
import com.dong.flourshop.infrastructure.messaging.TradeEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 消费库存预占/确认/释放结果事件，使用 JdbcMessageInbox 同事务去重。
 */
@Service
public class OrderReservationResults {
    private static final Logger log = LoggerFactory.getLogger(OrderReservationResults.class);
    private static final Set<String> REJECTION_CODES = Set.of("STOCK_NOT_ENOUGH", "BATCH_UNAVAILABLE");

    private final OrderStore store;
    private final TradeEvents events;
    private final JdbcMessageInbox inbox;
    private final OrderPaymentLifecycle paymentLifecycle;
    private final SeckillOrderCompensator compensator;

    public OrderReservationResults(OrderStore store,
                                   TradeEvents events,
                                   JdbcMessageInbox inbox,
                                   OrderPaymentLifecycle paymentLifecycle,
                                   org.springframework.beans.factory.ObjectProvider<SeckillOrderCompensator> compensatorProvider) {
        this.store = store;
        this.events = events;
        this.inbox = inbox;
        this.paymentLifecycle = paymentLifecycle;
        this.compensator = compensatorProvider.getIfAvailable();
    }

    public void receive(String tag, MessageEvent message) {
        var event = events.decode(tag, message);
        String trace = event.traceId() == null ? TraceContext.newId() : event.traceId();
        try (var scope = TraceContext.open(trace)) {
            boolean first = inbox.consumeOnce(TradeEvents.ORDER_GROUP, event.eventId(), () -> apply(event, trace));
            log.info("event=ORDER_INVENTORY_RESULT orderNo={} tag={} eventId={} firstDelivery={}",
                    event.aggregateId(), tag, event.eventId(), first);
        }
    }

    private void apply(TradeEvents.Envelope event, String trace) {
        if (paymentLifecycle.applyInventory(event)) {
            return;
        }
        String orderNo = event.aggregateId();
        var order = store.forResult(orderNo);
        if (order == null) {
            throw new IllegalArgumentException("Unknown order");
        }
        switch (event.eventType()) {
            case TradeEvents.RESERVED -> {
                var payload = events.payload(event, TradeEvents.Reserved.class);
                if (!orderNo.equals(payload.orderNo()) || !"RESERVED".equals(payload.reservationState())) {
                    throw invalid();
                }
                verifyBatches(store.items(order.itemSnapshot()), payload.allocations());
                if (store.markReserved(orderNo) && order.seckillCampaignId() == null) {
                    store.queueCartCleanup(orderNo, trace);
                }
            }
            case TradeEvents.REJECTED -> {
                var payload = events.payload(event, TradeEvents.Rejected.class);
                if (!orderNo.equals(payload.orderNo()) || payload.failureCode() == null
                        || !REJECTION_CODES.contains(payload.failureCode())) {
                    throw invalid();
                }
                if (store.markFailed(orderNo, "REJECTED", payload.failureCode())) {
                    store.returnQuota(order.userId());
                    notifySeckillFailure(order, orderNo, payload.failureCode());
                }
            }
            case TradeEvents.RELEASED -> {
                var payload = events.payload(event, TradeEvents.Released.class);
                if (!orderNo.equals(payload.orderNo()) || !"RELEASED".equals(payload.reservationState())) {
                    throw invalid();
                }
                if (store.markReleasedBeforePayment(orderNo)) {
                    store.returnQuota(order.userId());
                    notifySeckillFailure(order, orderNo, "RESERVATION_RELEASED");
                }
            }
            default -> throw invalid();
        }
    }

    private void notifySeckillFailure(OrderStore.EventOrder order, String orderNo, String failureCode) {
        if (order.seckillCampaignId() == null || compensator == null) {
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

    static void verifyBatches(List<OrderStore.QuotedItem> expectedItems, List<TradeEvents.Batch> batches) {
        if (batches == null || batches.isEmpty()) {
            throw invalid();
        }
        var expected = new HashMap<String, Integer>();
        for (var item : expectedItems) {
            expected.put(item.product().skuId(), item.quantity());
        }
        var allocated = new HashMap<String, Integer>();
        var batchIds = new HashSet<String>();
        for (var batch : batches) {
            if (batch == null || batch.quantity() < 1 || batch.quantity() > 100
                    || !TradeEvents.validOrderNo(batch.skuId())
                    || !TradeEvents.validOrderNo(batch.batchId())
                    || !batchIds.add(batch.batchId())
                    || batch.batchNo() == null || batch.batchNo().isBlank()) {
                throw invalid();
            }
            allocated.merge(batch.skuId(), batch.quantity(), Integer::sum);
        }
        if (!allocated.equals(expected)) {
            throw invalid();
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid inventory result event");
    }
}
