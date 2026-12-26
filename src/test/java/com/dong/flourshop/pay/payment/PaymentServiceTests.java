package com.dong.flourshop.pay.payment;

import com.dong.flourshop.common.checkout.PaymentContextProvider;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.infrastructure.messaging.JdbcMessageInbox;
import com.dong.flourshop.infrastructure.messaging.JdbcMessageOutbox;
import com.dong.flourshop.infrastructure.messaging.MessageEvent;
import com.dong.flourshop.infrastructure.messaging.TradeEvents;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentServiceTests {
    private static final String SECRET = "0123456789abcdef0123456789abcdef-mock-secret";
    private static final String MERCHANT = "flour-mock-merchant";

    private ObjectMapper json;
    private MockCallbackCodec codec;
    private PaymentStore store;
    private PaymentContextProvider orderContexts;
    private TradeEvents events;
    private JdbcMessageOutbox outbox;
    private JdbcMessageInbox inbox;
    private PlatformTransactionManager txManager;
    private PaymentService service;

    @BeforeEach
    void setUp() {
        json = new ObjectMapper();
        codec = new MockCallbackCodec(json, SECRET, MERCHANT);
        store = mock(PaymentStore.class);
        orderContexts = mock(PaymentContextProvider.class);
        events = new TradeEvents(json);
        outbox = mock(JdbcMessageOutbox.class);
        inbox = mock(JdbcMessageInbox.class);
        txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new PaymentService(store, orderContexts, codec, events, outbox, inbox, txManager, "SYNC", 2000L);
    }

    @Test
    void doCloseOnAlreadyClosedOrderReEmitsPaymentClosedEvent() {
        var control = new PaymentStore.Control("ord-100", 1L, 5000L, "CNY", "CLOSED", true, null);
        var session = new PaymentStore.Session("pay-100", "ord-100", 1L, "CLOSED", 5000L, "CNY",
                Instant.now().plusSeconds(600), null, null);
        when(store.claim("ord-100", 1L, 5000L, "CNY")).thenReturn(control);
        when(store.byOrder("ord-100")).thenReturn(session);

        var result = service.doClose("ord-100", 1L, 5000L, "CNY");

        assertEquals("CLOSED", result.state());
        assertEquals("pay-100", result.paymentNo());
        verify(store, never()).markCloseRequested(anyString());
        verify(store, never()).close(anyString());
        ArgumentCaptor<MessageEvent> eventCaptor = ArgumentCaptor.forClass(MessageEvent.class);
        verify(outbox).enqueue(eq(TradeEvents.PAYMENT_RESULT_TOPIC), eq(TradeEvents.PAYMENT_CLOSED),
                eq("ord-100"), eventCaptor.capture());
        var decoded = events.decode(TradeEvents.PAYMENT_CLOSED, eventCaptor.getValue());
        var payload = events.payload(decoded, TradeEvents.PaymentClosed.class);
        assertEquals("ord-100", payload.orderNo());
        assertEquals("pay-100", payload.paymentNo());
        assertEquals("CLOSED", payload.channelState());
    }

    @Test
    void doCloseOnAlreadyPaidOrderNeverCallsMarkCloseRequestedAndReEmitsSucceeded() {
        Instant paidAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        var control = new PaymentStore.Control("ord-200", 2L, 8800L, "CNY", "PAID", false, null);
        var session = new PaymentStore.Session("pay-200", "ord-200", 2L, "SUCCEEDED", 8800L, "CNY",
                paidAt.plusSeconds(600), "txn-200", paidAt);
        when(store.claim("ord-200", 2L, 8800L, "CNY")).thenReturn(control);
        when(store.byOrder("ord-200")).thenReturn(session);

        var result = service.doClose("ord-200", 2L, 8800L, "CNY");

        assertEquals("PAID", result.state());
        verify(store, never()).markCloseRequested(anyString());
        verify(store, never()).close(anyString());
        verify(outbox).enqueue(eq(TradeEvents.PAYMENT_RESULT_TOPIC), eq(TradeEvents.PAYMENT_SUCCEEDED),
                eq("ord-200"), any(MessageEvent.class));
    }

    @Test
    void markCloseRequestedSqlGuardsOpenAndUnrequestedState() {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        when(jdbc.sql(sqlCaptor.capture())).thenReturn(spec);
        when(spec.param("ord-300")).thenReturn(spec);
        when(spec.update()).thenReturn(1);

        var realStore = new PaymentStore(jdbc);
        assertTrue(realStore.markCloseRequested("ord-300"));
        String sql = sqlCaptor.getValue();
        assertTrue(sql.contains("state = 'OPEN'"));
        assertTrue(sql.contains("close_requested = FALSE"));
    }

    @Test
    void mockCallbackCodecSignsVerifiesAndRejectsTamperedOrExpiredCallbacks() {
        assertThrows(IllegalArgumentException.class, () -> new MockCallbackCodec(json, "   ", MERCHANT));
        assertThrows(IllegalArgumentException.class, () -> new MockCallbackCodec(json, "too-short", MERCHANT));

        Instant paidAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        byte[] body = codec.encode("evt-1", "pay-1", 1200L, paidAt);
        var proof = codec.sign(body);
        var verified = codec.verify(body, proof.timestamp(), proof.nonce(), proof.signature());
        assertEquals("evt-1", verified.payload().eventId());
        assertEquals("pay-1", verified.payload().paymentNo());
        assertEquals(1200L, verified.payload().amountFen());

        // Tampered body
        byte[] tampered = new String(body, StandardCharsets.UTF_8).replace("1200", "1300").getBytes(StandardCharsets.UTF_8);
        BusinessException tamperedError = assertThrows(BusinessException.class,
                () -> codec.verify(tampered, proof.timestamp(), proof.nonce(), proof.signature()));
        assertEquals(ErrorCode.BAD_CALLBACK.name(), tamperedError.getBusinessCode());

        // Expired timestamp
        String expiredTs = Long.toString(Instant.now().getEpochSecond() - 600);
        BusinessException expiredError = assertThrows(BusinessException.class,
                () -> codec.verify(body, expiredTs, proof.nonce(), proof.signature()));
        assertEquals(ErrorCode.BAD_CALLBACK.name(), expiredError.getBusinessCode());
    }

    @Test
    void callbackSettlesOpenOrderAndEnqueuesPaymentSucceeded() {
        Instant paidAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        var control = new PaymentStore.Control("ord-400", 5L, 2500L, "CNY", "OPEN", false, null);
        var session = new PaymentStore.Session("pay-400", "ord-400", 5L, "PENDING", 2500L, "CNY",
                paidAt.plusSeconds(600), null, null);
        when(store.byNumber("pay-400")).thenReturn(session);
        when(store.lock("ord-400")).thenReturn(control);
        when(store.mockEvent("pay-400")).thenReturn(null);
        when(store.callbackDigest("evt-400")).thenReturn(null);
        when(store.nonceEvent(anyString())).thenReturn(null);

        byte[] body = codec.encode("evt-400", "pay-400", 2500L, paidAt);
        var proof = codec.sign(body);
        service.callback(body, proof.timestamp(), proof.nonce(), proof.signature());

        verify(store).storeCallback(eq("evt-400"), anyString(), eq("pay-400"));
        verify(store).storeNonce(eq(proof.nonce()), eq("evt-400"));
        verify(store).paid("ord-400", "pay-400", "mock-evt-400", paidAt, false);
        verify(outbox).enqueue(eq(TradeEvents.PAYMENT_RESULT_TOPIC), eq(TradeEvents.PAYMENT_SUCCEEDED),
                eq("ord-400"), any(MessageEvent.class));
    }
}
