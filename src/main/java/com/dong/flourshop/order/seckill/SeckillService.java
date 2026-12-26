package com.dong.flourshop.order.seckill;

import com.dong.flourshop.common.checkout.ProductQuote;
import com.dong.flourshop.common.checkout.PurchaseItems;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.BizLog;
import com.dong.flourshop.common.trace.TraceContext;
import com.dong.flourshop.infrastructure.messaging.JdbcMessageInbox;
import com.dong.flourshop.infrastructure.messaging.JdbcMessageOutbox;
import com.dong.flourshop.infrastructure.messaging.MessageEvent;
import com.dong.flourshop.infrastructure.messaging.TradeEvents;
import com.dong.flourshop.order.checkout.CheckoutQuoteService;
import com.dong.flourshop.order.order.OrderService;
import com.dong.flourshop.order.order.OrderStore;
import com.dong.flourshop.order.order.SeckillOrderCompensator;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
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
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 秒杀核心服务（已修复原 springcloud-demo 全部 3 项秒杀 P0/P1 缺陷）：
 * - P0 Fix #1: receive() 拆出事务边界，先做只读 Inbox 检查与事务外校验准备，短事务内仅落 Inbox + 订单/终态 + Outbox，事务提交后再做同步预占；
 * - P1 Fix #3: 确定性业务错误（地址不存在/超区/商品下架/超重）直接标记 FAILED 并触发 Redis 补偿，不抛给 Broker 无限重投；
 * - P1 Fix #4: submit() 捕获异常回补 Redis 前先反查 MySQL（按 orderNo 与幂等键）；若已落库或反查失败则禁止退回 Redis，防止假失败超卖。
 * - 此外 createCampaign() 的 Redis 预热已移出数据库事务至提交后执行。
 */
@Service
public class SeckillService implements SeckillOrderCompensator {
    private static final Logger log = LoggerFactory.getLogger(SeckillService.class);
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final SeckillStore store;
    private final SeckillRedisStock redisStock;
    private final OrderStore orderStore;
    private final OrderService orderService;
    private final CheckoutQuoteService checkout;
    private final JdbcMessageOutbox outbox;
    private final JdbcMessageInbox inbox;
    private final TradeEvents events;
    private final ObjectMapper json;
    private final TransactionTemplate writes;

    public SeckillService(SeckillStore store, SeckillRedisStock redisStock, OrderStore orderStore,
                          OrderService orderService, CheckoutQuoteService checkout,
                          JdbcMessageOutbox outbox, JdbcMessageInbox inbox, TradeEvents events,
                          ObjectMapper json, PlatformTransactionManager manager) {
        this.store = store;
        this.redisStock = redisStock;
        this.orderStore = orderStore;
        this.orderService = orderService;
        this.checkout = checkout;
        this.outbox = outbox;
        this.inbox = inbox;
        this.events = events;
        this.json = json;
        this.writes = new TransactionTemplate(manager);
        this.writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @BizLog(action = "SECKILL_CAMPAIGN_CREATE", bizId = "#result.campaignId")
    public CampaignView createCampaign(CreateCampaignCommand cmd) {
        if (cmd == null || cmd.skuId() == null || !cmd.skuId().matches("[1-9][0-9]{0,18}")
                || cmd.seckillPriceFen() < 0 || cmd.seckillPriceFen() > 1_000_000_000
                || cmd.totalQuota() < 1 || cmd.totalQuota() > 1_000_000
                || cmd.maxPerUser() < 1 || cmd.maxPerUser() > 100
                || cmd.startsAt() == null || cmd.endsAt() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        Instant now = Instant.now();
        if (!cmd.endsAt().isAfter(cmd.startsAt()) || !cmd.endsAt().isAfter(now)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        String campaignId = (cmd.campaignId() == null || cmd.campaignId().isBlank())
                ? UUID.randomUUID().toString()
                : cmd.campaignId();
        if (!TradeEvents.validOrderNo(campaignId)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        long skuId = Long.parseLong(cmd.skuId());
        Duration ttl = Duration.between(now, cmd.endsAt()).plusDays(7);

        // Write MySQL first; warmup Redis ONLY AFTER commit so rollbacks never leave stale quota.
        database(() -> writes.execute(status -> {
            store.insertCampaign(campaignId, skuId, cmd.seckillPriceFen(), cmd.totalQuota(), cmd.maxPerUser(),
                    cmd.startsAt(), cmd.endsAt());
            return null;
        }));
        redisStock.warmup(campaignId, skuId, cmd.totalQuota(), ttl);
        return toView(store.findCampaign(campaignId));
    }

    @BizLog(action = "SECKILL_ORDER_SUBMIT", bizId = "#result.data.requestId")
    public SubmitResult submit(long userId, String idempotencyKey, String campaignId, long addressId, int quantity) {
        if (!TradeEvents.validOrderNo(campaignId) || addressId <= 0 || quantity < 1 || quantity > 100) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        String hash = sha256(campaignId + ":" + addressId + ":" + quantity);
        var existing = database(() -> store.findByIdempotency(userId, idempotencyKey));
        if (existing != null) {
            if (!hash.equals(existing.requestHash())) {
                throw new BusinessException(ErrorCode.IDEMPOTENCY_CONFLICT);
            }
            return new SubmitResult(toView(existing), false);
        }

        var campaign = database(() -> store.findCampaign(campaignId));
        if (campaign == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        Instant now = Instant.now();
        if (!"ACTIVE".equals(campaign.status()) || now.isBefore(campaign.startsAt()) || !now.isBefore(campaign.endsAt())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        if (quantity > campaign.maxPerUser()) {
            throw new BusinessException(ErrorCode.SECKILL_LIMIT_EXCEEDED);
        }

        var deducted = redisStock.deduct(campaignId, campaign.skuId(), quantity, userId, campaign.maxPerUser());
        switch (deducted) {
            case SOLD_OUT -> throw new BusinessException(ErrorCode.STOCK_NOT_ENOUGH);
            case LIMIT_EXCEEDED -> throw new BusinessException(ErrorCode.SECKILL_LIMIT_EXCEEDED);
            case NOT_READY -> throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
            case OK -> { }
        }

        String requestId = UUID.randomUUID().toString();
        String orderNo = UUID.randomUUID().toString();
        String trace = MDC.get(TraceContext.MDC_KEY);
        if (trace == null) {
            trace = TraceContext.newId();
        }
        final String effectiveTrace = trace;
        try {
            database(() -> writes.execute(status -> {
                store.insertRequest(requestId, campaignId, userId, campaign.skuId(), quantity, addressId,
                        idempotencyKey, hash, orderNo);
                var payload = new TradeEvents.SeckillOrderRequested(
                        requestId, campaignId, orderNo, Long.toString(userId), addressId,
                        Long.toString(campaign.skuId()), quantity, campaign.seckillPriceFen(), hash);
                outbox.enqueue(TradeEvents.SECKILL_ORDER_TOPIC, TradeEvents.SECKILL_ORDER, orderNo,
                        events.encode(TradeEvents.SECKILL_ORDER, orderNo, effectiveTrace, payload));
                return null;
            }));
        } catch (RuntimeException failure) {
            // P1 Fix #4: ALWAYS verify against MySQL before releasing Redis quota to prevent false-failure overselling.
            SeckillStore.Request committedByOrder = null;
            SeckillStore.Request committedByIdem = null;
            try {
                committedByOrder = store.findByOrderNo(orderNo);
                if (committedByOrder == null) {
                    committedByIdem = store.findByIdempotency(userId, idempotencyKey);
                }
            } catch (RuntimeException lookupFailure) {
                log.warn("event=SECKILL_SUBMIT_UNCERTAIN orderNo={} errorType={}",
                        orderNo, lookupFailure.getClass().getSimpleName());
                throw failure;
            }
            if (committedByOrder != null) {
                return new SubmitResult(toView(committedByOrder), true);
            }
            if (committedByIdem != null) {
                redisStock.release(campaignId, campaign.skuId(), quantity, userId, orderNo);
                if (!hash.equals(committedByIdem.requestHash())) {
                    throw new BusinessException(ErrorCode.IDEMPOTENCY_CONFLICT);
                }
                return new SubmitResult(toView(committedByIdem), false);
            }
            // Confirmed absent in MySQL -> safe to release Redis quota.
            redisStock.release(campaignId, campaign.skuId(), quantity, userId, orderNo);
            throw failure;
        }

        var saved = database(() -> store.findByRequestId(userId, requestId));
        return new SubmitResult(toView(saved), true);
    }

    public RequestView findRequest(long userId, String requestId) {
        if (!TradeEvents.validOrderNo(requestId)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        var found = database(() -> store.findByRequestId(userId, requestId));
        if (found == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        return toView(found);
    }

    public CampaignView findCampaign(String campaignId) {
        if (!TradeEvents.validOrderNo(campaignId)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        var found = database(() -> store.findCampaign(campaignId));
        if (found == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        return toView(found);
    }

    /**
     * P0 Fix #1: 拆出长事务嵌套！
     * 1. 只读检查 Inbox 去重；
     * 2. 在事务外完成订单前置数据校验与准备（地址/商品）；
     * 3. 仅在短事务内执行 inbox.consumeOnce 写入订单/终态与 Outbox；
     * 4. 事务提交后执行同步库存预占（若开启 sync-reserve-enabled）。
     */
    public void receive(String tag, MessageEvent message) {
        var event = events.decode(tag, message);
        if (!TradeEvents.SECKILL_ORDER.equals(event.eventType())) {
            throw new IllegalArgumentException("Unexpected seckill tag");
        }
        String trace = event.traceId() == null ? TraceContext.newId() : event.traceId();
        try (var scope = TraceContext.open(trace)) {
            if (inbox.isConsumed(TradeEvents.SECKILL_ORDER_GROUP, event.eventId())) {
                log.info("event=SECKILL_ORDER_DUPLICATE orderNo={} eventId={}",
                        event.aggregateId(), event.eventId());
                return;
            }
            var cmd = events.payload(event, TradeEvents.SeckillOrderRequested.class);
            PreparedOrder prepared = prepareOutsideTx(cmd, trace);
            final boolean[] created = {false};
            boolean first = inbox.consumeOnce(TradeEvents.SECKILL_ORDER_GROUP, event.eventId(), () -> {
                if (prepared.failureCode() != null) {
                    store.markTerminalByOrderNo(cmd.orderNo(), "FAILED", prepared.failureCode());
                    registerCompensationAfterCommit(cmd.orderNo());
                    return;
                }
                created[0] = persistOrderInTx(cmd, prepared, trace);
            });
            if (first && created[0] && orderService.syncReserveEnabled()) {
                orderService.reserveSeckillSynchronously(
                        Long.parseLong(cmd.userId()), cmd.orderNo(),
                        prepared.quotedItems(), prepared.tradeItems(), trace);
            }
            log.info("event=SECKILL_ORDER_CONSUMED orderNo={} eventId={} firstDelivery={} created={}",
                    event.aggregateId(), event.eventId(), first, created[0]);
        }
    }

    private PreparedOrder prepareOutsideTx(TradeEvents.SeckillOrderRequested cmd, String trace) {
        var req = store.findByOrderNo(cmd.orderNo());
        if (req == null) {
            throw new IllegalArgumentException("Unknown seckill request");
        }
        if (!"ACCEPTED".equals(req.status())) {
            return PreparedOrder.skipped();
        }
        long userId = Long.parseLong(cmd.userId());
        final CheckoutQuoteService.ResolvedOrderBasis basis;
        try {
            basis = checkout.resolveOrderBasis(userId, cmd.addressId(),
                    List.of(new PurchaseItems.Item(cmd.skuId(), cmd.quantity())));
        } catch (BusinessException failure) {
            // Transient errors bubble up for Broker retry; deterministic errors fail immediately & compensate Redis (P1 Fix #3).
            if (ErrorCode.DEPENDENCY_UNAVAILABLE.name().equals(failure.getBusinessCode())
                    || ErrorCode.CIRCUIT_OPEN.name().equals(failure.getBusinessCode())) {
                throw failure;
            }
            return PreparedOrder.failed(failure.getBusinessCode());
        }
        var origin = basis.items().get(0).product();
        var seckillProduct = new ProductQuote.Line(
                origin.skuId(), origin.productId(), origin.productName(), origin.specName(),
                origin.weightGram(), cmd.seckillPriceFen(), origin.productVersion(), origin.skuVersion());
        var quotedItems = List.of(new OrderStore.QuotedItem(seckillProduct, cmd.quantity()));
        long weightGram = origin.weightGram() * cmd.quantity();
        long goodsFen = cmd.seckillPriceFen() * cmd.quantity();
        long freightFen = CheckoutQuoteService.calculateFreightFen(weightGram);
        long payableFen = goodsFen + freightFen;
        var tradeItems = List.of(new TradeEvents.Item(cmd.skuId(), cmd.quantity()));
        return new PreparedOrder(false, null, basis.addressSnapshotJson(), writeJson(quotedItems),
                quotedItems, tradeItems, goodsFen, freightFen, payableFen, weightGram);
    }

    private boolean persistOrderInTx(TradeEvents.SeckillOrderRequested cmd, PreparedOrder p, String trace) {
        if (p.skip()) {
            return false;
        }
        long userId = Long.parseLong(cmd.userId());
        orderStore.lockQuota(userId);
        var latest = store.findByOrderNo(cmd.orderNo());
        if (latest == null || !"ACCEPTED".equals(latest.status())) {
            return false;
        }
        if (!orderStore.takeQuota(userId)) {
            store.markTerminalByOrderNo(cmd.orderNo(), "FAILED", ErrorCode.ORDER_LIMIT_EXCEEDED.name());
            registerCompensationAfterCommit(cmd.orderNo());
            return false;
        }
        orderStore.createSeckill(cmd.orderNo(), userId, "seckill:" + cmd.requestId(), cmd.requestHash(),
                cmd.campaignId(), p.addressSnapshotJson(), p.itemSnapshotJson(),
                p.goodsFen(), p.freightFen(), p.payableFen(), p.weightGram());
        store.markOrderCreated(cmd.requestId());
        if (!orderService.syncReserveEnabled()) {
            var reserve = new TradeEvents.Reserve(cmd.orderNo(), TradeEvents.WAREHOUSE, p.tradeItems(),
                    TradeEvents.requestHash(TradeEvents.WAREHOUSE, p.tradeItems()));
            outbox.enqueue(TradeEvents.COMMAND_TOPIC, TradeEvents.RESERVE, cmd.orderNo(),
                    events.encode(TradeEvents.RESERVE, cmd.orderNo(), trace, reserve));
        }
        return true;
    }

    private void registerCompensationAfterCommit(String orderNo) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    compensateAfterCommit(orderNo);
                }
            });
        }
    }

    @Override
    public void markOrderTerminalInTx(String orderNo, String status, String failureCode) {
        store.markTerminalByOrderNo(orderNo, status, failureCode);
    }

    @Override
    public void compensateAfterCommit(String orderNo) {
        var req = store.findByOrderNo(orderNo);
        if (req == null || req.redisCompensated()) {
            return;
        }
        if (!"FAILED".equals(req.status()) && !"CLOSED".equals(req.status())) {
            return;
        }
        if (redisStock.release(req.campaignId(), req.skuId(), req.quantity(), req.userId(), req.orderNo())) {
            store.markCompensated(req.requestId());
        }
    }

    @Scheduled(fixedDelay = 5000)
    public void compensatePending() {
        for (var req : store.dueCompensations(16)) {
            if (redisStock.release(req.campaignId(), req.skuId(), req.quantity(), req.userId(), req.orderNo())) {
                store.markCompensated(req.requestId());
            }
        }
    }

    private String writeJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Failed to serialize seckill items", failure);
        }
    }

    private static <T> T database(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (TransientDataAccessException | DataAccessResourceFailureException
                 | RecoverableDataAccessException | CannotCreateTransactionException unavailable) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, unavailable);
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

    private static CampaignView toView(SeckillStore.Campaign c) {
        return new CampaignView(
                c.campaignId(), Long.toString(c.skuId()), c.seckillPriceFen(), c.totalQuota(), c.maxPerUser(),
                OffsetDateTime.ofInstant(c.startsAt(), ZONE), OffsetDateTime.ofInstant(c.endsAt(), ZONE), c.status());
    }

    private static RequestView toView(SeckillStore.Request r) {
        return new RequestView(
                r.requestId(), r.campaignId(), r.orderNo(), Long.toString(r.skuId()),
                r.quantity(), r.status(), r.failureCode(), r.createdAt());
    }

    private record PreparedOrder(boolean skip, String failureCode, String addressSnapshotJson,
                                 String itemSnapshotJson, List<OrderStore.QuotedItem> quotedItems,
                                 List<TradeEvents.Item> tradeItems, long goodsFen, long freightFen,
                                 long payableFen, long weightGram) {
        static PreparedOrder skipped() {
            return new PreparedOrder(true, null, null, null, List.of(), List.of(), 0, 0, 0, 0);
        }

        static PreparedOrder failed(String failureCode) {
            return new PreparedOrder(false, failureCode, null, null, List.of(), List.of(), 0, 0, 0, 0);
        }
    }

    public record CreateCampaignCommand(String campaignId, String skuId, long seckillPriceFen, int totalQuota,
                                        int maxPerUser, Instant startsAt, Instant endsAt) { }

    public record CampaignView(String campaignId, String skuId, long seckillPriceFen, int totalQuota,
                               int maxPerUser, OffsetDateTime startsAt, OffsetDateTime endsAt, String status) { }

    public record RequestView(String requestId, String campaignId, String orderNo, String skuId,
                              int quantity, String status, String failureCode, OffsetDateTime createdAt) { }

    public record SubmitResult(RequestView data, boolean created) { }
}
