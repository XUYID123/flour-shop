package com.dong.flourshop.inventory.reservation;

import com.dong.flourshop.common.checkout.PurchaseItems;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.trace.TraceContext;
import com.dong.flourshop.infrastructure.messaging.JdbcMessageInbox;
import com.dong.flourshop.infrastructure.messaging.JdbcMessageOutbox;
import com.dong.flourshop.infrastructure.messaging.MessageEvent;
import com.dong.flourshop.infrastructure.messaging.TradeEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SortedMap;

/**
 * FEFO 库存预占、确认与释放服务（同时支持单体同步本地调用与 RocketMQ 异步命令消费）。
 * 锁顺序固定：先锁 inventory_reservation(order_no)，再按 sku_id 升序锁 sku_stock，最后按 (expires_on, batch_id) 锁批次。
 */
@Service
public class ReservationCommands {
    static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final Logger log = LoggerFactory.getLogger(ReservationCommands.class);

    private final ReservationStore store;
    private final TradeEvents events;
    private final JdbcMessageInbox inbox;
    private final JdbcMessageOutbox outbox;
    private final TransactionTemplate transactions;

    public ReservationCommands(ReservationStore store, TradeEvents events,
                               JdbcMessageInbox inbox, JdbcMessageOutbox outbox,
                               PlatformTransactionManager manager) {
        this.store = store;
        this.events = events;
        this.inbox = inbox;
        this.outbox = outbox;
        this.transactions = new TransactionTemplate(manager);
        this.transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public ReservationViews.ReserveResult reserveSync(ReservationViews.ReserveRequest request) {
        if (request == null || !TradeEvents.validOrderNo(request.orderNo())
                || !TradeEvents.WAREHOUSE.equals(request.warehouseId())
                || request.items() == null || request.items().isEmpty() || request.items().size() > 20
                || request.items().stream().anyMatch(Objects::isNull)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        var quantities = PurchaseItems.validated(request.items().stream()
                .map(item -> new PurchaseItems.Item(item.skuId(), item.quantity())).toList());
        var tradeItems = request.items().stream()
                .map(item -> new TradeEvents.Item(item.skuId(), item.quantity())).toList();
        String hash = TradeEvents.requestHash(request.warehouseId(), tradeItems);
        if (!hash.equals(request.requestHash())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        try {
            return transactions.execute(status -> {
                String number = request.orderNo();
                var existing = store.lock(number);
                if (existing.hash() != null && !hash.equals(existing.hash())) {
                    throw new BusinessException(ErrorCode.IDEMPOTENCY_CONFLICT);
                }
                if (!"PENDING".equals(existing.state())) {
                    List<ReservationViews.ReservedBatch> allocations = ("RESERVED".equals(existing.state())
                            || "CONFIRMED".equals(existing.state()))
                            ? store.allocations(number).stream()
                                    .map(b -> new ReservationViews.ReservedBatch(
                                            b.skuId(), b.batchId(), b.batchNo(), b.quantity()))
                                    .toList()
                            : List.of();
                    return new ReservationViews.ReserveResult(number, existing.state(), allocations, existing.failureCode());
                }

                var plan = new ArrayList<PlannedBatch>();
                var failures = new ArrayList<String>();
                String failure = plan(quantities, LocalDate.now(BUSINESS_ZONE), plan, failures);
                if (failure != null) {
                    store.update(number, "REJECTED", hash, failure);
                    return new ReservationViews.ReserveResult(number, "REJECTED", List.of(), failure);
                }
                quantities.forEach(store::reserveSku);
                for (var batch : plan) {
                    store.reserveBatch(number, batch.sku(), batch.batch(), batch.quantity());
                }
                store.update(number, "RESERVED", hash, null);
                var allocations = plan.stream().map(batch -> new ReservationViews.ReservedBatch(
                        Long.toString(batch.sku()), Long.toString(batch.batch().id()),
                        batch.batch().number(), batch.quantity())).toList();
                return new ReservationViews.ReserveResult(number, "RESERVED", allocations, null);
            });
        } catch (TransientDataAccessException | DataAccessResourceFailureException
                 | RecoverableDataAccessException | CannotCreateTransactionException unavailable) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, unavailable);
        }
    }

    public void receive(String tag, MessageEvent message) {
        var event = events.decode(tag, message);
        String trace = event.traceId() == null ? TraceContext.newId() : event.traceId();
        try (var scope = TraceContext.open(trace)) {
            boolean first = inbox.consumeOnce(TradeEvents.INVENTORY_GROUP, event.eventId(), () -> {
                switch (tag) {
                    case TradeEvents.RESERVE -> reserve(event, trace);
                    case TradeEvents.RELEASE -> release(event, trace);
                    case TradeEvents.CONFIRM -> confirm(event, trace);
                    default -> throw invalid();
                }
            });
            log.info("event=INVENTORY_RESERVATION_COMMAND orderNo={} eventId={} tag={} firstDelivery={}",
                    event.aggregateId(), event.eventId(), tag, first);
        }
    }

    private void reserve(TradeEvents.Envelope event, String trace) {
        var request = events.payload(event, TradeEvents.Reserve.class);
        String number = event.aggregateId();
        if (!number.equals(request.orderNo()) || !TradeEvents.WAREHOUSE.equals(request.warehouseId())
                || request.items() == null || request.items().isEmpty() || request.items().size() > 20
                || request.items().stream().anyMatch(Objects::isNull)) {
            throw invalid();
        }
        var quantities = PurchaseItems.validated(request.items().stream()
                .map(item -> new PurchaseItems.Item(item.skuId(), item.quantity())).toList());
        String hash = TradeEvents.requestHash(request.warehouseId(), request.items());
        if (!hash.equals(request.requestHash())) {
            throw invalid();
        }

        var existing = store.lock(number);
        if (existing.hash() != null && !hash.equals(existing.hash())) {
            throw invalid();
        }
        if (!"PENDING".equals(existing.state())) {
            return;
        }
        var plan = new ArrayList<PlannedBatch>();
        var failures = new ArrayList<String>();
        String failure = plan(quantities, LocalDate.now(BUSINESS_ZONE), plan, failures);
        if (failure != null) {
            store.update(number, "REJECTED", hash, failure);
            outbox.enqueue(TradeEvents.RESULT_TOPIC, TradeEvents.REJECTED, number,
                    events.encode(TradeEvents.REJECTED, number, trace,
                            new TradeEvents.Rejected(number, failure, List.copyOf(failures))));
            return;
        }
        quantities.forEach(store::reserveSku);
        for (var batch : plan) {
            store.reserveBatch(number, batch.sku(), batch.batch(), batch.quantity());
        }
        store.update(number, "RESERVED", hash, null);
        var allocations = plan.stream().map(batch -> new TradeEvents.Batch(
                Long.toString(batch.sku()), Long.toString(batch.batch().id()),
                batch.batch().number(), batch.quantity())).toList();
        outbox.enqueue(TradeEvents.RESULT_TOPIC, TradeEvents.RESERVED, number,
                events.encode(TradeEvents.RESERVED, number, trace,
                        new TradeEvents.Reserved(number, "RESERVED", allocations)));
    }

    private String plan(SortedMap<Long, Integer> quantities, LocalDate today,
                        List<PlannedBatch> plan, List<String> failures) {
        String failure = null;
        for (var line : quantities.entrySet()) {
            long sku = line.getKey();
            int needed = line.getValue();
            Long available = store.lockStock(sku);
            if (available == null || available < needed) {
                failures.add(Long.toString(sku));
                failure = "STOCK_NOT_ENOUGH";
                continue;
            }
            for (var batch : store.sellableBatches(sku, today)) {
                int take = (int) Math.min(needed, batch.available());
                plan.add(new PlannedBatch(sku, batch, take));
                needed -= take;
                if (needed == 0) {
                    break;
                }
            }
            if (needed != 0) {
                failures.add(Long.toString(sku));
                if (failure == null) {
                    failure = "BATCH_UNAVAILABLE";
                }
            }
        }
        return failure;
    }

    private void release(TradeEvents.Envelope event, String trace) {
        String number = event.aggregateId();
        var request = events.payload(event, TradeEvents.Release.class);
        if (!number.equals(request.orderNo()) || request.reason() == null
                || request.reason().isBlank() || request.reason().length() > 200) {
            throw invalid();
        }
        var existing = store.lock(number);
        switch (existing.state()) {
            case "RELEASED" -> { return; }
            case "CONFIRMED" -> {
                rejectOperation(number, "RELEASE", "CONFIRMED", trace);
                return;
            }
            case "RESERVED" -> applyBatches(number, false);
            case "PENDING", "REJECTED" -> { }
            default -> throw invalid();
        }
        store.update(number, "RELEASED", existing.hash(), null);
        outbox.enqueue(TradeEvents.RESULT_TOPIC, TradeEvents.RELEASED, number,
                events.encode(TradeEvents.RELEASED, number, trace,
                        new TradeEvents.Released(number, "RELEASED")));
    }

    private void confirm(TradeEvents.Envelope event, String trace) {
        String number = event.aggregateId();
        var request = events.payload(event, TradeEvents.Confirm.class);
        if (!number.equals(request.orderNo()) || !TradeEvents.validOrderNo(request.paymentNo())) {
            throw invalid();
        }
        var existing = store.lock(number);
        switch (existing.state()) {
            case "CONFIRMED" -> {
                if (!request.paymentNo().equals(store.confirmedPayment(number))) {
                    throw invalid();
                }
                return;
            }
            case "RESERVED" -> {
                applyBatches(number, true);
                store.confirm(number, request.paymentNo());
                outbox.enqueue(TradeEvents.RESULT_TOPIC, TradeEvents.CONFIRMED, number,
                        events.encode(TradeEvents.CONFIRMED, number, trace,
                                new TradeEvents.Confirmed(number, "CONFIRMED")));
            }
            case "PENDING" -> {
                store.update(number, "RELEASED", null, null);
                rejectOperation(number, "CONFIRM", "RELEASED", trace);
            }
            default -> rejectOperation(number, "CONFIRM", existing.state(), trace);
        }
    }

    private void rejectOperation(String number, String operation, String state, String trace) {
        outbox.enqueue(TradeEvents.RESULT_TOPIC, TradeEvents.INVENTORY_OPERATION_REJECTED, number,
                events.encode(TradeEvents.INVENTORY_OPERATION_REJECTED, number, trace,
                        new TradeEvents.InventoryOperationRejected(number, operation, state, "INVALID_RESERVATION_STATE")));
    }

    private void applyBatches(String orderNo, boolean confirm) {
        var items = store.items(orderNo);
        if (items.isEmpty()) {
            throw new IllegalStateException("Reservation has no allocation");
        }
        var today = LocalDate.now(BUSINESS_ZONE);
        long lockedSku = 0;
        for (var item : items) {
            if (item.skuId() != lockedSku) {
                lockedSku = item.skuId();
                if (store.lockStock(lockedSku) == null) {
                    throw new IllegalStateException("Missing reserved stock");
                }
            }
            var batch = store.lockBatch(lockedSku, item.batchId());
            if (confirm) {
                store.confirmBatch(orderNo, item, batch);
            } else {
                store.releaseBatch(orderNo, item, batch, batch.sellable(today));
            }
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid reservation command");
    }

    private record PlannedBatch(long sku, ReservationStore.Batch batch, int quantity) { }
}
