package com.dong.flourshop.order.order;

import com.dong.flourshop.common.checkout.PaymentClosePort;
import com.dong.flourshop.common.checkout.ProductQuote;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.infrastructure.messaging.JdbcMessageInbox;
import com.dong.flourshop.infrastructure.messaging.JdbcMessageOutbox;
import com.dong.flourshop.infrastructure.messaging.MessageEvent;
import com.dong.flourshop.infrastructure.messaging.TradeEvents;
import com.dong.flourshop.inventory.reservation.ReservationCommands;
import com.dong.flourshop.inventory.reservation.ReservationQueries;
import com.dong.flourshop.inventory.reservation.ReservationViews;
import com.dong.flourshop.order.checkout.CheckoutQuote;
import com.dong.flourshop.order.checkout.CheckoutQuoteService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderDomainTests {
    private OrderStore orderStore;
    private OrderPaymentStore paymentStore;
    private FulfillmentStore fulfillmentStore;
    private CheckoutQuoteService checkout;
    private JdbcMessageOutbox outbox;
    private JdbcMessageInbox inbox;
    private TradeEvents events;
    private ReservationCommands inventoryCommands;
    private ReservationQueries inventoryQueries;
    private ObjectProvider<SeckillOrderCompensator> compensatorProvider;
    private ObjectProvider<PaymentClosePort> closePortProvider;
    private PlatformTransactionManager txManager;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        orderStore = mock(OrderStore.class);
        paymentStore = mock(OrderPaymentStore.class);
        fulfillmentStore = mock(FulfillmentStore.class);
        checkout = mock(CheckoutQuoteService.class);
        outbox = mock(JdbcMessageOutbox.class);
        inbox = mock(JdbcMessageInbox.class);
        events = new TradeEvents(new ObjectMapper());
        inventoryCommands = mock(ReservationCommands.class);
        inventoryQueries = mock(ReservationQueries.class);
        compensatorProvider = mock(ObjectProvider.class);
        closePortProvider = mock(ObjectProvider.class);
        txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
    }

    private OrderPaymentLifecycle lifecycle(boolean syncClose) {
        return new OrderPaymentLifecycle(paymentStore, orderStore, events, outbox, inbox, txManager,
                compensatorProvider, closePortProvider, syncClose);
    }

    private OrderService orderService(boolean syncReserve, OrderPaymentLifecycle lifecycle) {
        return new OrderService(orderStore, checkout, outbox, events, inventoryCommands, lifecycle,
                compensatorProvider, txManager, syncReserve);
    }

    private static OrderView sampleView(String orderNo, String status, String inventory, String payment) {
        var line = new CheckoutQuote.Line("101", "高筋面粉", "5kg", 2500L, 2, 5000L, 5000L);
        var addr = new OrderView.Address("Alice", "13800000000", "310115", "Road 1");
        var now = OffsetDateTime.now(ZoneOffset.ofHours(8));
        return new OrderView(orderNo, status, inventory, payment, "CNY", 5000L, 1000L, 6000L, 10_000L,
                List.of(line), addr, now, now.plusMinutes(15), null, null, null, null, null);
    }

    private static OrderStore.Quote validQuote(String id, String hash, String consumed, boolean expired) {
        return new OrderStore.Quote(id, 10L, "{}", "[]", "CNY", 5000L, 1000L, 6000L, 10_000L, hash, consumed, expired);
    }

    @Test
    void orderCreateEnqueuesAsyncReserveCommandWhenSyncReserveDisabled() {
        var lc = lifecycle(false);
        var service = orderService(false, lc);
        var quoted = List.of(new OrderStore.QuotedItem(
                new ProductQuote.Line("101", "1", "高筋面粉", "5kg", 5000L, 2500L, 1L, 1L), 2));
        when(orderStore.replay(1L, "idem-key-12345678")).thenReturn(null);
        when(orderStore.quote(1L, "quote-1", false)).thenReturn(validQuote("quote-1", "v1", null, false));
        when(orderStore.quote(1L, "quote-1", true)).thenReturn(validQuote("quote-1", "v1", null, false));
        when(orderStore.items("[]")).thenReturn(quoted);
        when(checkout.currentVersion(eq(1L), eq(10L), anyList())).thenReturn("v1");
        when(orderStore.takeQuota(1L)).thenReturn(true);
        when(orderStore.detail(eq(1L), anyString()))
                .thenReturn(new OrderStore.Stored(1L, "h", sampleView("ord-1", "PREPARING", "PENDING", "NONE")));

        OrderView result = service.create(1L, "idem-key-12345678", "quote-1");

        assertEquals("PREPARING", result.orderStatus());
        verify(orderStore).takeQuota(1L);
        verify(outbox).enqueue(eq(TradeEvents.COMMAND_TOPIC), eq(TradeEvents.RESERVE), anyString(), any(MessageEvent.class));
        verify(inventoryCommands, never()).reserveSync(any());
    }

    @Test
    void orderCreateEnforcesSyncReserveAndMarksUnpaidWithCartCleanup() {
        var lc = lifecycle(false);
        var service = orderService(true, lc);
        var quoted = List.of(new OrderStore.QuotedItem(
                new ProductQuote.Line("101", "1", "高筋面粉", "5kg", 5000L, 2500L, 1L, 1L), 2));
        when(orderStore.replay(1L, "idem-key-sync-001")).thenReturn(null);
        when(orderStore.quote(1L, "quote-2", false)).thenReturn(validQuote("quote-2", "v1", null, false));
        when(orderStore.quote(1L, "quote-2", true)).thenReturn(validQuote("quote-2", "v1", null, false));
        when(orderStore.items("[]")).thenReturn(quoted);
        when(checkout.currentVersion(eq(1L), eq(10L), anyList())).thenReturn("v1");
        when(orderStore.takeQuota(1L)).thenReturn(true);
        when(orderStore.markReserved(anyString())).thenReturn(true);
        when(inventoryCommands.reserveSync(any())).thenAnswer(inv -> {
            ReservationViews.ReserveRequest req = inv.getArgument(0);
            return new ReservationViews.ReserveResult(req.orderNo(), "RESERVED",
                    List.of(new ReservationViews.ReservedBatch("101", "10", "B001", 2)), null);
        });
        when(orderStore.detail(eq(1L), anyString()))
                .thenReturn(new OrderStore.Stored(1L, "h", sampleView("ord-sync", "UNPAID", "RESERVED", "NONE")));

        OrderView result = service.create(1L, "idem-key-sync-001", "quote-2");

        assertEquals("UNPAID", result.orderStatus());
        verify(orderStore).markReserved(anyString());
        verify(orderStore).queueCartCleanup(anyString(), any());
        verify(outbox, never()).enqueue(eq(TradeEvents.COMMAND_TOPIC), eq(TradeEvents.RESERVE), anyString(), any());
    }

    @Test
    void orderCreateRejectsUsedExpiredPriceChangedAndQuotaExceeded() {
        var service = orderService(false, lifecycle(false));
        var quoted = List.of(new OrderStore.QuotedItem(
                new ProductQuote.Line("101", "1", "高筋面粉", "5kg", 5000L, 2500L, 1L, 1L), 1));
        when(orderStore.replay(anyLong(), anyString())).thenReturn(null);
        when(orderStore.items("[]")).thenReturn(quoted);

        when(orderStore.quote(1L, "q-used", false)).thenReturn(validQuote("q-used", "v1", "ord-old", false));
        assertEquals(ErrorCode.QUOTE_USED.name(),
                assertThrows(BusinessException.class, () -> service.create(1L, "k1", "q-used")).getBusinessCode());

        when(orderStore.quote(1L, "q-exp", false)).thenReturn(validQuote("q-exp", "v1", null, true));
        assertEquals(ErrorCode.QUOTE_EXPIRED.name(),
                assertThrows(BusinessException.class, () -> service.create(1L, "k2", "q-exp")).getBusinessCode());

        when(orderStore.quote(1L, "q-price", false)).thenReturn(validQuote("q-price", "v1", null, false));
        when(orderStore.quote(1L, "q-price", true)).thenReturn(validQuote("q-price", "v1", null, false));
        when(checkout.currentVersion(eq(1L), eq(10L), anyList())).thenReturn("v2");
        assertEquals(ErrorCode.PRICE_CHANGED.name(),
                assertThrows(BusinessException.class, () -> service.create(1L, "k3", "q-price")).getBusinessCode());

        when(orderStore.quote(1L, "q-quota", false)).thenReturn(validQuote("q-quota", "v1", null, false));
        when(orderStore.quote(1L, "q-quota", true)).thenReturn(validQuote("q-quota", "v1", null, false));
        when(checkout.currentVersion(eq(1L), eq(10L), anyList())).thenReturn("v1");
        when(orderStore.takeQuota(1L)).thenReturn(false);
        assertEquals(ErrorCode.ORDER_LIMIT_EXCEEDED.name(),
                assertThrows(BusinessException.class, () -> service.create(1L, "k4", "q-quota")).getBusinessCode());
    }

    @Test
    void cancelFallsBackToOutboxWhenSyncClosePortThrows() {
        var port = mock(PaymentClosePort.class);
        when(closePortProvider.getIfAvailable()).thenReturn(port);
        when(port.closeByOrder(anyString(), anyString(), anyLong(), anyString()))
                .thenThrow(new RuntimeException("downstream timeout"));
        var lc = lifecycle(true);
        var row = new OrderPaymentStore.Row("ord-c1", 1L, 6000L, "CNY", "UNPAID", "RESERVED",
                "NONE", null, null, OffsetDateTime.now().plusMinutes(10), null, null, 0);
        var cancelView = new OrderPaymentLifecycle.Cancellation("can-1", "ord-c1", "PENDING", "changed mind",
                OffsetDateTime.now(), null, null, "/api/v1/orders/ord-c1");
        when(paymentStore.lock("ord-c1")).thenReturn(row);
        when(paymentStore.cancellation("ord-c1", 1L)).thenReturn(null)
                .thenReturn(new OrderPaymentStore.CancellationRow("cancel-key-123456", cancelView));

        var created = lc.cancel(1L, "ord-c1", "cancel-key-123456", "changed mind");

        assertTrue(created.created());
        assertFalse(created.settled());
        verify(paymentStore).startClose("ord-c1", "USER_CANCEL");
        verify(outbox).enqueue(eq(TradeEvents.PAYMENT_COMMAND_TOPIC), eq(TradeEvents.PAYMENT_CLOSE),
                eq("ord-c1"), any(MessageEvent.class));
        verify(paymentStore, never()).completeClose(anyString(), any());
    }

    @Test
    void receivePaymentClosedCompletesCloseAndReleasesInventory() {
        var lc = lifecycle(false);
        var row = new OrderPaymentStore.Row("ord-p1", 7L, 6000L, "CNY", "CLOSING", "RESERVED",
                "NONE", null, null, OffsetDateTime.now().plusMinutes(5), null, "USER_CANCEL", 0);
        when(paymentStore.lock("ord-p1")).thenReturn(row);
        doAnswer(inv -> {
            ((Runnable) inv.getArgument(2)).run();
            return true;
        }).when(inbox).consumeOnce(eq(TradeEvents.ORDER_PAYMENT_GROUP), any(), any());

        MessageEvent msg = events.encode(TradeEvents.PAYMENT_CLOSED, "ord-p1", "trace-1",
                new TradeEvents.PaymentClosed("ord-p1", "pay-p1", "CLOSED"));
        lc.receive(TradeEvents.PAYMENT_CLOSED, msg);

        verify(paymentStore).completeClose("ord-p1", "pay-p1");
        verify(orderStore).returnQuota(7L);
        verify(outbox).enqueue(eq(TradeEvents.COMMAND_TOPIC), eq(TradeEvents.RELEASE),
                eq("ord-p1"), any(MessageEvent.class));
    }

    @Test
    void receiveLatePaymentSucceededStartsRefund() {
        var lc = lifecycle(false);
        var row = new OrderPaymentStore.Row("ord-late", 8L, 6000L, "CNY", "CLOSED", "RELEASED",
                "CLOSED", "pay-late", null, OffsetDateTime.now().minusMinutes(1), null, "PAYMENT_TIMEOUT", 0);
        when(paymentStore.lock("ord-late")).thenReturn(row);
        doAnswer(inv -> {
            ((Runnable) inv.getArgument(2)).run();
            return true;
        }).when(inbox).consumeOnce(eq(TradeEvents.ORDER_PAYMENT_GROUP), any(), any());

        MessageEvent msg = events.encode(TradeEvents.PAYMENT_SUCCEEDED, "ord-late", "trace-2",
                new TradeEvents.PaymentSucceeded("ord-late", "pay-late", "txn-late", 6000L, "CNY",
                        Instant.now().toString(), true));
        lc.receive(TradeEvents.PAYMENT_SUCCEEDED, msg);

        verify(paymentStore).startRefund(eq("ord-late"), eq("pay-late"), anyString(), any(), eq("LATE_PAYMENT"), eq(false));
        verify(outbox).enqueue(eq(TradeEvents.PAYMENT_COMMAND_TOPIC), eq(TradeEvents.PAYMENT_REFUND),
                eq("ord-late"), any(MessageEvent.class));
    }

    @Test
    void fulfillmentShipValidatesConfirmedSellableUnexpiredAndMatchingQuantities() {
        var service = new FulfillmentService(orderStore, fulfillmentStore, inventoryQueries, txManager);
        var locked = new FulfillmentStore.LockedOrder("PAID", "CONFIRMED", "SUCCEEDED", null);
        when(fulfillmentStore.lock("ord-s1", null)).thenReturn(locked);
        when(orderStore.adminDetail("ord-s1"))
                .thenReturn(new OrderStore.Stored(1L, "h", sampleView("ord-s1", "PAID", "CONFIRMED", "SUCCEEDED")));

        // Expired batch rejected
        when(inventoryQueries.allocation("ord-s1")).thenReturn(new ReservationViews.Allocation(
                "ord-s1", "CONFIRMED", true,
                List.of(new ReservationViews.BatchAllocation("101", "1", "B1", 2, LocalDate.now(), "SELLABLE"))));
        assertEquals(ErrorCode.STATE_CONFLICT.name(),
                assertThrows(BusinessException.class,
                        () -> service.ship("ord-s1", 99L, "ship-key-12345678", "SF", "SF123456")).getBusinessCode());

        // Non-sellable batch rejected
        when(inventoryQueries.allocation("ord-s1")).thenReturn(new ReservationViews.Allocation(
                "ord-s1", "CONFIRMED", true,
                List.of(new ReservationViews.BatchAllocation("101", "1", "B1", 2, LocalDate.now().plusDays(30), "BLOCKED"))));
        assertEquals(ErrorCode.STATE_CONFLICT.name(),
                assertThrows(BusinessException.class,
                        () -> service.ship("ord-s1", 99L, "ship-key-12345678", "SF", "SF123456")).getBusinessCode());

        // Quantity mismatch rejected
        when(inventoryQueries.allocation("ord-s1")).thenReturn(new ReservationViews.Allocation(
                "ord-s1", "CONFIRMED", true,
                List.of(new ReservationViews.BatchAllocation("101", "1", "B1", 1, LocalDate.now().plusDays(30), "SELLABLE"))));
        assertEquals(ErrorCode.DEPENDENCY_UNAVAILABLE.name(),
                assertThrows(BusinessException.class,
                        () -> service.ship("ord-s1", 99L, "ship-key-12345678", "SF", "SF123456")).getBusinessCode());

        // Valid shipment succeeds
        when(inventoryQueries.allocation("ord-s1")).thenReturn(new ReservationViews.Allocation(
                "ord-s1", "CONFIRMED", true,
                List.of(new ReservationViews.BatchAllocation("101", "1", "B1", 2, LocalDate.now().plusDays(30), "SELLABLE"))));
        var shipped = service.ship("ord-s1", 99L, "ship-key-12345678", "SF", "SF123456");
        assertTrue(shipped.created());
        verify(fulfillmentStore).ship(eq("ord-s1"), eq("SF"), eq("SF123456"), anyList());
        verify(fulfillmentStore).bindRequest(eq("ord-s1"), eq(99L), eq("ship-key-12345678"), anyString());
    }
}
