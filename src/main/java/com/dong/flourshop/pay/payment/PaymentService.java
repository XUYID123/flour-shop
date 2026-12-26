package com.dong.flourshop.pay.payment;

import com.dong.flourshop.common.checkout.PaymentClosePort;
import com.dong.flourshop.common.checkout.PaymentContext;
import com.dong.flourshop.common.checkout.PaymentContextProvider;
import com.dong.flourshop.common.checkout.PurchaseItems;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.BizLog;
import com.dong.flourshop.common.trace.TraceContext;
import com.dong.flourshop.infrastructure.messaging.JdbcMessageInbox;
import com.dong.flourshop.infrastructure.messaging.JdbcMessageOutbox;
import com.dong.flourshop.infrastructure.messaging.MessageEvent;
import com.dong.flourshop.infrastructure.messaging.TradeEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 支付核心服务：
 * - 实现 PaymentClosePort 解耦 order 域同步关单；
 * - 通过 PaymentContextProvider 读取订单上下文，避免与 order 形成循环依赖；
 * - 修复原 P0（doClose 遇已 CLOSED 重发 PAYMENT_CLOSED 回执自愈卡单）；
 * - 修复原 P1（markCloseRequested 仅首次在 state='OPEN' 时登记时间戳，不覆盖不污染 PAID）。
 */
@Service
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression("!'${flour.pay.mock.secret:}'.isBlank()")
public class PaymentService implements PaymentClosePort {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private static final Set<String> REFUND_REASONS = Set.of("LATE_PAYMENT", "INVENTORY_EXCEPTION");
    private static final Set<String> SUPPORTED_PROVIDERS = Set.of(
            "MOCK", "WECHAT_JSAPI", "CORPORATE_TRANSFER", "MONTHLY_CREDIT");

    private final PaymentStore store;
    private final PaymentContextProvider orderContexts;
    private final MockCallbackCodec mock;
    private final WechatPayV3Codec wechatCodec;
    private final WechatPayProperties wechatProperties;
    private final TradeEvents events;
    private final JdbcMessageOutbox outbox;
    private final JdbcMessageInbox inbox;
    private final TransactionTemplate transactions;
    private final String channelMode;
    private final long confirmDelayMs;

    public PaymentService(PaymentStore store,
                          PaymentContextProvider orderContexts,
                          MockCallbackCodec mock,
                          TradeEvents events,
                          JdbcMessageOutbox outbox,
                          JdbcMessageInbox inbox,
                          PlatformTransactionManager manager,
                          @Value("${flour.trade.pay-channel-mode:SYNC}") String channelMode,
                          @Value("${flour.trade.pay-confirm-delay-ms:2000}") long confirmDelayMs) {
        this(store, orderContexts, mock, (WechatPayV3Codec) null, (WechatPayProperties) null,
                events, outbox, inbox, manager, channelMode, confirmDelayMs);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public PaymentService(PaymentStore store,
                          PaymentContextProvider orderContexts,
                          MockCallbackCodec mock,
                          org.springframework.beans.factory.ObjectProvider<WechatPayV3Codec> wechatCodecProvider,
                          org.springframework.beans.factory.ObjectProvider<WechatPayProperties> wechatPropertiesProvider,
                          TradeEvents events,
                          JdbcMessageOutbox outbox,
                          JdbcMessageInbox inbox,
                          PlatformTransactionManager manager,
                          @Value("${flour.trade.pay-channel-mode:SYNC}") String channelMode,
                          @Value("${flour.trade.pay-confirm-delay-ms:2000}") long confirmDelayMs) {
        this(store, orderContexts, mock,
                wechatCodecProvider == null ? null : wechatCodecProvider.getIfAvailable(),
                wechatPropertiesProvider == null ? null : wechatPropertiesProvider.getIfAvailable(),
                events, outbox, inbox, manager, channelMode, confirmDelayMs);
    }

    PaymentService(PaymentStore store,
                   PaymentContextProvider orderContexts,
                   MockCallbackCodec mock,
                   WechatPayV3Codec wechatCodec,
                   WechatPayProperties wechatProperties,
                   TradeEvents events,
                   JdbcMessageOutbox outbox,
                   JdbcMessageInbox inbox,
                   PlatformTransactionManager manager,
                   String channelMode,
                   long confirmDelayMs) {
        this.store = store;
        this.orderContexts = orderContexts;
        this.mock = mock;
        this.wechatCodec = wechatCodec;
        this.wechatProperties = wechatProperties;
        this.events = events;
        this.outbox = outbox;
        this.inbox = inbox;
        this.channelMode = channelMode;
        this.confirmDelayMs = confirmDelayMs;
        this.transactions = new TransactionTemplate(manager);
        this.transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @BizLog(action = "PAYMENT_SESSION_CREATE", bizId = "#result.data.paymentNo")
    public Created<PaymentViews.Session> create(long user, String orderNo, String provider, String key) {
        validId(orderNo);
        if (provider == null || !SUPPORTED_PROVIDERS.contains(provider)) {
            throw error(ErrorCode.VALIDATION_ERROR);
        }
        if ("WECHAT_JSAPI".equals(provider) && wechatCodec == null) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, "微信支付尚未配置");
        }
        var previous = replay(user, orderNo, key);
        if (previous != null) {
            return previous;
        }
        boolean offline = isOfflineProvider(provider);
        String initialStatus = offline ? "AWAITING_OFFLINE_CONFIRM" : "PENDING";
        try {
            var order = orderContext(user, orderNo);
            requirePayable(order);
            return database(() -> transactions.execute(status -> {
                var control = store.claim(orderNo, user, order.amountFen(), order.currency());
                var existing = replay(user, orderNo, key);
                if (existing != null) {
                    return existing;
                }
                requireOrder(control, user, order.amountFen(), order.currency());
                if (!"OPEN".equals(control.state()) || control.closeRequested()) {
                    throw error(ErrorCode.STATE_CONFLICT);
                }
                requirePayable(order);
                var payment = store.byOrder(orderNo);
                if (payment != null) {
                    store.bind(user, key, payment.paymentNo());
                    return new Created<>(view(payment), false);
                }
                String number = UUID.randomUUID().toString();
                if ("MOCK".equals(provider)) {
                    store.create(number, orderNo, order.expiresAt().toInstant());
                } else {
                    store.create(number, orderNo, provider, null, initialStatus, order.expiresAt().toInstant());
                }
                store.bind(user, key, number);
                if (offline) {
                    orderContexts.markOfflinePending(orderNo, provider);
                }
                return new Created<>(view(store.byNumber(number)), true);
            }));
        } catch (DuplicateKeyException | BusinessException failure) {
            var committed = replay(user, orderNo, key);
            if (committed != null) {
                return committed;
            }
            throw failure;
        }
    }

    public PaymentViews.Session find(long user, String paymentNo) {
        validId(paymentNo);
        var result = database(() -> store.byNumber(paymentNo));
        if (result == null || result.userId() != user) {
            throw error(ErrorCode.NOT_FOUND);
        }
        return view(result);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PaymentViews.Control reconciliation(String orderNo) {
        validId(orderNo);
        return database(() -> {
            var control = store.control(orderNo);
            if (control == null) {
                throw error(ErrorCode.NOT_FOUND);
            }
            var payment = store.byOrder(orderNo);
            String status = control.refundStatus() == null
                    ? (payment == null ? ("CLOSED".equals(control.state()) ? "CLOSED" : "NONE") : payment.status())
                    : "REFUNDED";
            return new PaymentViews.Control(orderNo, control.state(), status,
                    payment == null ? null : payment.paymentNo(),
                    control.amountFen(), control.currency(), control.closeRequested(), control.refundStatus());
        });
    }

    public void callback(byte[] body, String timestamp, String nonce, String signature) {
        var verified = mock.verify(body, timestamp, nonce, signature);
        var fact = verified.payload();
        try {
            database(() -> transactions.execute(status -> {
                var session = store.byNumber(fact.paymentNo());
                if (session == null) {
                    throw MockCallbackCodec.bad();
                }
                var control = store.lock(session.orderNo());
                session = store.byNumber(fact.paymentNo());
                validateFact(session, fact);
                var generated = store.mockEvent(fact.paymentNo());
                if (generated != null && !Arrays.equals(generated.body(), body)) {
                    throw MockCallbackCodec.bad();
                }
                String hash = store.callbackDigest(fact.eventId());
                String usedNonce = store.nonceEvent(verified.nonce());
                if ((hash != null && !hash.equals(verified.digest()))
                        || (usedNonce != null && !usedNonce.equals(fact.eventId()))) {
                    throw MockCallbackCodec.bad();
                }
                if (hash == null) {
                    store.storeCallback(fact.eventId(), verified.digest(), fact.paymentNo());
                }
                if (usedNonce == null) {
                    store.storeNonce(verified.nonce(), fact.eventId());
                }
                settle(control, session, fact, trace());
                return null;
            }));
        } catch (DuplicateKeyException conflicting) {
            throw MockCallbackCodec.bad();
        }
    }

    /**
     * 微信支付 V3 回调：签名校验与 AEAD_AES_256_GCM 解密严格在数据库事务外完成。
     */
    public void wechatCallback(byte[] rawBody, String timestamp, String nonce, String signature) {
        if (wechatCodec == null) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, "微信支付回调未启用");
        }
        var verified = wechatCodec.verifyAndDecrypt(rawBody, timestamp, nonce, signature);
        var fact = verified.payload();
        try {
            database(() -> transactions.execute(status -> {
                var session = store.byNumber(fact.paymentNo());
                if (session == null || !"WECHAT_JSAPI".equals(session.provider())) {
                    throw WechatPayV3Codec.bad();
                }
                var control = store.lock(session.orderNo());
                session = store.byNumber(fact.paymentNo());
                validateFact(session, fact);
                String hash = store.callbackDigest(fact.eventId());
                String usedNonce = store.nonceEvent(verified.nonce());
                if ((hash != null && !hash.equals(verified.digest()))
                        || (usedNonce != null && !usedNonce.equals(fact.eventId()))) {
                    throw WechatPayV3Codec.bad();
                }
                if (hash == null) {
                    store.storeCallback(fact.eventId(), verified.digest(), fact.paymentNo());
                }
                if (usedNonce == null) {
                    store.storeNonce(verified.nonce(), fact.eventId());
                }
                settle(control, session, fact, trace());
                return null;
            }));
        } catch (DuplicateKeyException conflicting) {
            throw WechatPayV3Codec.bad();
        }
    }

    /**
     * 管理员确认对公转账或月结挂账收款，推进订单进入 PAID 并登记 PAYMENT_SUCCEEDED Outbox 事件。
     */
    @BizLog(action = "OFFLINE_PAYMENT_CONFIRM", bizId = "#p0")
    public PaymentViews.Session confirmOfflinePayment(String orderNo, String referenceNo) {
        validId(orderNo);
        if (referenceNo == null || referenceNo.isBlank() || referenceNo.length() > 64
                || !TradeEvents.validOrderNo(referenceNo)) {
            throw error(ErrorCode.VALIDATION_ERROR);
        }
        return database(() -> transactions.execute(status -> {
            var control = store.lock(orderNo);
            var session = store.byOrder(orderNo);
            if (control == null || session == null || !isOfflineProvider(session.provider())) {
                throw error(ErrorCode.NOT_FOUND);
            }
            if ("SUCCEEDED".equals(session.status()) && "PAID".equals(control.state())) {
                if (session.offlineReference() != null && !session.offlineReference().equals(referenceNo)) {
                    throw error(ErrorCode.IDEMPOTENCY_CONFLICT);
                }
                return view(session);
            }
            if (!"OPEN".equals(control.state()) || !"AWAITING_OFFLINE_CONFIRM".equals(session.status())) {
                throw error(ErrorCode.STATE_CONFLICT);
            }
            Instant paidAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
            store.confirmOffline(orderNo, session.paymentNo(), referenceNo, paidAt);
            outbox.enqueue(TradeEvents.PAYMENT_RESULT_TOPIC, TradeEvents.PAYMENT_SUCCEEDED, orderNo,
                    events.encode(TradeEvents.PAYMENT_SUCCEEDED, orderNo, trace(),
                            new TradeEvents.PaymentSucceeded(orderNo, session.paymentNo(),
                                    referenceNo, session.amountFen(), session.currency(),
                                    paidAt.toString(), false)));
            var updated = store.byNumber(session.paymentNo());
            return view(updated == null ? session : updated);
        }));
    }

    public Created<PaymentViews.Event> createMockEvent(String paymentNo, String type) {
        validId(paymentNo);
        if (!"SUCCEEDED".equals(type)) {
            throw error(ErrorCode.VALIDATION_ERROR);
        }
        return database(() -> transactions.execute(status -> {
            var payment = store.byNumber(paymentNo);
            if (payment == null) {
                throw error(ErrorCode.NOT_FOUND);
            }
            var control = store.lock(payment.orderNo());
            var existing = store.mockEvent(paymentNo);
            if (existing != null) {
                return new Created<>(view(existing), false);
            }
            if (!"OPEN".equals(control.state()) || control.closeRequested()) {
                throw error(ErrorCode.STATE_CONFLICT);
            }
            String eventId = UUID.randomUUID().toString();
            Instant when = Instant.now().truncatedTo(ChronoUnit.MILLIS);
            var event = new PaymentStore.MockEvent(eventId, paymentNo,
                    mock.encode(eventId, paymentNo, control.amountFen(), when), when, trace());
            store.insertMockEvent(event);
            return new Created<>(view(event), true);
        }));
    }

    public PaymentViews.Event mockEvent(String paymentNo, String eventId) {
        validId(paymentNo);
        validId(eventId);
        var event = database(() -> store.mockEvent(paymentNo));
        if (event == null || !event.id().equals(eventId)) {
            throw error(ErrorCode.NOT_FOUND);
        }
        return view(event);
    }

    void deliverMockCallbacks() {
        for (var event : store.dueCallbacks()) {
            try (var scope = TraceContext.open(event.traceId() == null ? TraceContext.newId() : event.traceId())) {
                var proof = mock.sign(event.body());
                callback(event.body(), proof.timestamp(), proof.nonce(), proof.signature());
                store.delivered(event.id());
            } catch (RuntimeException failure) {
                store.callbackRetry(event.id());
                log.warn("event=MOCK_CALLBACK_RETRY eventId={} errorType={}", event.id(), failure.getClass().getSimpleName());
            }
        }
    }

    public void receive(String tag, MessageEvent message) {
        var event = events.decode(tag, message);
        String trace = event.traceId() == null ? TraceContext.newId() : event.traceId();
        try (var scope = TraceContext.open(trace)) {
            boolean first = inbox.consumeOnce(TradeEvents.PAYMENT_GROUP, message.eventId(), () -> {
                switch (tag) {
                    case TradeEvents.PAYMENT_CLOSE -> close(event.aggregateId(),
                            events.payload(event, TradeEvents.PaymentClose.class));
                    case TradeEvents.PAYMENT_REFUND -> refund(event.aggregateId(),
                            events.payload(event, TradeEvents.PaymentRefund.class));
                    default -> throw new IllegalArgumentException("Unexpected payment tag");
                }
            });
            log.info("event=PAYMENT_COMMAND orderNo={} eventId={} tag={} firstDelivery={}",
                    event.aggregateId(), message.eventId(), tag, first);
        }
    }

    private void close(String orderNo, TradeEvents.PaymentClose close) {
        long user = PurchaseItems.positiveId(close.userId());
        if (!orderNo.equals(close.orderNo()) || !"CNY".equals(close.currency()) || close.amountFen() < 0
                || close.amountFen() > 1_000_000_000 || close.reason() == null || close.reason().isBlank()) {
            throw badMessage();
        }
        doClose(orderNo, user, close.amountFen(), close.currency());
    }

    @Override
    public CloseResult closeByOrder(String orderNo, String userId, long amountFen, String currency) {
        validId(orderNo);
        if (!"CNY".equals(currency) || amountFen < 0 || amountFen > 1_000_000_000) {
            throw error(ErrorCode.VALIDATION_ERROR);
        }
        long user = PurchaseItems.positiveId(userId);
        return database(() -> transactions.execute(status -> doClose(orderNo, user, amountFen, currency)));
    }

    /**
     * P0 Fix #2: 已 CLOSED 时重发 PAYMENT_CLOSED 回执，确保上游 CLOSING 卡单在回执丢失时可自愈；
     * P1 Fix #5: 仅在 OPEN 且未请求过关单时登记 close_requested_at，避免覆盖时间戳与污染 PAID。
     */
    CloseResult doClose(String orderNo, long user, long amountFen, String currency) {
        var control = store.claim(orderNo, user, amountFen, currency);
        requireOrder(control, user, amountFen, currency);
        var session = store.byOrder(orderNo);
        String paymentNo = session == null ? null : session.paymentNo();

        if ("CLOSED".equals(control.state())) {
            // Re-emit PAYMENT_CLOSED so resendClose heals any lost receipt downstream.
            send(TradeEvents.PAYMENT_CLOSED, orderNo, new TradeEvents.PaymentClosed(orderNo, paymentNo, "CLOSED"));
            return new CloseResult(orderNo, "CLOSED", paymentNo);
        }
        if ("PAID".equals(control.state())) {
            if (session != null && session.txn() != null && session.paidAt() != null) {
                send(TradeEvents.PAYMENT_SUCCEEDED, orderNo, new TradeEvents.PaymentSucceeded(
                        orderNo, session.paymentNo(), session.txn(),
                        session.amountFen(), session.currency(), session.paidAt().toString(), false));
            }
            return new CloseResult(orderNo, "PAID", paymentNo);
        }

        // Only records close_requested_at on first OPEN -> close_requested transition.
        store.markCloseRequested(orderNo);
        if (session != null) {
            var fact = store.mockEvent(session.paymentNo());
            if (fact != null) {
                settle(control, session, mock.parse(fact.body()), trace());
                return new CloseResult(orderNo, "PAID", paymentNo);
            }
        }
        if (!"SYNC".equalsIgnoreCase(channelMode)) {
            return new CloseResult(orderNo, "CLOSING", paymentNo);
        }
        store.close(orderNo);
        send(TradeEvents.PAYMENT_CLOSED, orderNo, new TradeEvents.PaymentClosed(orderNo, paymentNo, "CLOSED"));
        return new CloseResult(orderNo, "CLOSED", paymentNo);
    }

    void confirmChannelCloses() {
        if ("SYNC".equalsIgnoreCase(channelMode)) {
            return;
        }
        Instant before = Instant.now().minusMillis(confirmDelayMs);
        for (int i = 0; i < 4; i++) {
            boolean found = Boolean.TRUE.equals(database(() -> transactions.execute(status -> {
                var control = store.dueCloseConfirm(before);
                if (control == null) {
                    return false;
                }
                var session = store.byOrder(control.orderNo());
                store.close(control.orderNo());
                send(TradeEvents.PAYMENT_CLOSED, control.orderNo(), new TradeEvents.PaymentClosed(
                        control.orderNo(), session == null ? null : session.paymentNo(), "CLOSED"));
                log.info("event=CHANNEL_CLOSE_CONFIRMED orderNo={}", control.orderNo());
                return true;
            })));
            if (!found) {
                return;
            }
        }
    }

    private void refund(String orderNo, TradeEvents.PaymentRefund command) {
        if (!orderNo.equals(command.orderNo()) || !TradeEvents.validOrderNo(command.refundNo())
                || !TradeEvents.validOrderNo(command.paymentNo()) || command.reason() == null
                || !REFUND_REASONS.contains(command.reason())) {
            throw badMessage();
        }
        var control = store.lock(orderNo);
        var payment = store.byOrder(orderNo);
        if (control == null || payment == null || !"SUCCEEDED".equals(payment.status())
                || !payment.paymentNo().equals(command.paymentNo())
                || control.amountFen() != command.amountFen()) {
            throw badMessage();
        }
        String existing = store.refundNumber(orderNo);
        if (existing != null) {
            if (!existing.equals(command.refundNo())) {
                throw badMessage();
            }
            return;
        }
        var when = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        store.refund(orderNo, payment.paymentNo(), command.refundNo(), control.amountFen(), command.reason(), when);
        send(TradeEvents.PAYMENT_REFUNDED, orderNo, new TradeEvents.PaymentRefunded(
                orderNo, payment.paymentNo(), command.refundNo(), command.amountFen(), when.toString()));
    }

    private void settle(PaymentStore.Control control, PaymentStore.Session session,
                        MockCallbackCodec.Payload fact, String trace) {
        validateFact(session, fact);
        if (session.txn() != null) {
            if (!session.txn().equals(fact.providerTransactionNo())
                    || !session.paidAt().equals(fact.paidInstant().truncatedTo(ChronoUnit.MILLIS))) {
                throw MockCallbackCodec.bad();
            }
            return;
        }
        boolean late = "CLOSED".equals(control.state());
        Instant paid = fact.paidInstant().truncatedTo(ChronoUnit.MILLIS);
        store.paid(session.orderNo(), session.paymentNo(), fact.providerTransactionNo(), paid, late);
        outbox.enqueue(TradeEvents.PAYMENT_RESULT_TOPIC, TradeEvents.PAYMENT_SUCCEEDED, session.orderNo(),
                events.encode(TradeEvents.PAYMENT_SUCCEEDED, session.orderNo(), trace,
                        new TradeEvents.PaymentSucceeded(session.orderNo(), session.paymentNo(),
                                fact.providerTransactionNo(), session.amountFen(), session.currency(),
                                paid.toString(), late)));
    }

    private static void validateFact(PaymentStore.Session session, MockCallbackCodec.Payload fact) {
        if (!session.paymentNo().equals(fact.paymentNo()) || session.amountFen() != fact.amountFen()
                || !session.currency().equals(fact.currency())
                || fact.paidInstant().isBefore(session.expiry().minusSeconds(905))) {
            throw MockCallbackCodec.bad();
        }
    }

    private PaymentContext orderContext(long user, String orderNo) {
        PaymentContext order = orderContexts.load(user, orderNo);
        if (order == null || !orderNo.equals(order.orderNo())
                || !Long.toString(user).equals(order.userId())
                || !"CNY".equals(order.currency())
                || order.amountFen() < 0 || order.amountFen() > 1_000_000_000) {
            throw error(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }
        return order;
    }

    private static void requirePayable(PaymentContext order) {
        if (!"UNPAID".equals(order.orderStatus()) || order.expiresAt() == null
                || !order.expiresAt().toInstant().isAfter(Instant.now())) {
            throw error(ErrorCode.STATE_CONFLICT);
        }
    }

    private static void requireOrder(PaymentStore.Control row, long user, long amount, String currency) {
        if (row.userId() != user || row.amountFen() != amount || !row.currency().equals(currency)) {
            throw badMessage();
        }
    }

    private Created<PaymentViews.Session> replay(long user, String orderNo, String key) {
        var payment = database(() -> store.byRequest(user, key));
        if (payment == null) {
            return null;
        }
        if (!orderNo.equals(payment.orderNo())) {
            throw error(ErrorCode.IDEMPOTENCY_CONFLICT);
        }
        return new Created<>(view(payment), false);
    }

    private void send(String tag, String orderNo, Object payload) {
        outbox.enqueue(TradeEvents.PAYMENT_RESULT_TOPIC, tag, orderNo,
                events.encode(tag, orderNo, trace(), payload));
    }

    private static String trace() {
        return MDC.get(TraceContext.MDC_KEY);
    }

    private PaymentViews.Session view(PaymentStore.Session row) {
        String provider = row.provider() == null ? "MOCK" : row.provider();
        PaymentViews.ClientParams params;
        if ("WECHAT_JSAPI".equals(provider) && wechatCodec != null && row.prepayId() != null) {
            params = wechatCodec.signJsapiParams(row.prepayId());
        } else if ("CORPORATE_TRANSFER".equals(provider)) {
            String note = wechatProperties != null ? wechatProperties.corporateBankNote()
                    : "请联系销售获取对公银行账户，转账备注订单号";
            params = PaymentViews.ClientParams.offline(note + "（单号：" + row.orderNo() + "）");
        } else if ("MONTHLY_CREDIT".equals(provider)) {
            String note = wechatProperties != null ? wechatProperties.monthlyCreditNote()
                    : "已登记月结挂账，财务核销后自动安排发货";
            params = PaymentViews.ClientParams.offline(note + "（单号：" + row.orderNo() + "）");
        } else {
            params = new PaymentViews.ClientParams(row.paymentNo());
        }
        return new PaymentViews.Session(row.paymentNo(), row.orderNo(), provider, row.status(),
                row.amountFen(), row.currency(), OffsetDateTime.ofInstant(row.expiry(), ZONE), params);
    }

    private static boolean isOfflineProvider(String provider) {
        return "CORPORATE_TRANSFER".equals(provider) || "MONTHLY_CREDIT".equals(provider);
    }

    private static PaymentViews.Event view(PaymentStore.MockEvent row) {
        return new PaymentViews.Event(row.id(), row.paymentNo(), "SUCCEEDED",
                OffsetDateTime.ofInstant(row.createdAt(), ZONE));
    }

    private static <T> T database(Supplier<T> action) {
        try {
            return action.get();
        } catch (TransientDataAccessException | DataAccessResourceFailureException
                 | RecoverableDataAccessException | CannotCreateTransactionException unavailable) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, unavailable);
        }
    }

    private static void validId(String id) {
        if (!TradeEvents.validOrderNo(id)) {
            throw error(ErrorCode.VALIDATION_ERROR);
        }
    }

    private static BusinessException error(ErrorCode code) {
        return new BusinessException(code);
    }

    private static IllegalArgumentException badMessage() {
        return new IllegalArgumentException("Invalid payment command");
    }

    public record Created<T>(T data, boolean created) { }
}
