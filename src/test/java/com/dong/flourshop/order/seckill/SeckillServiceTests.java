package com.dong.flourshop.order.seckill;

import com.dong.flourshop.common.checkout.ProductQuote;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.infrastructure.messaging.JdbcMessageInbox;
import com.dong.flourshop.infrastructure.messaging.JdbcMessageOutbox;
import com.dong.flourshop.infrastructure.messaging.MessageEvent;
import com.dong.flourshop.infrastructure.messaging.TradeEvents;
import com.dong.flourshop.order.checkout.CheckoutQuoteService;
import com.dong.flourshop.order.order.OrderService;
import com.dong.flourshop.order.order.OrderStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SeckillServiceTests {
    private SeckillStore store;
    private SeckillRedisStock redisStock;
    private OrderStore orderStore;
    private OrderService orderService;
    private CheckoutQuoteService checkout;
    private JdbcMessageOutbox outbox;
    private JdbcMessageInbox inbox;
    private TradeEvents events;
    private PlatformTransactionManager txManager;
    private SeckillService service;

    @BeforeEach
    void setUp() {
        store = mock(SeckillStore.class);
        redisStock = mock(SeckillRedisStock.class);
        orderStore = mock(OrderStore.class);
        orderService = mock(OrderService.class);
        checkout = mock(CheckoutQuoteService.class);
        outbox = mock(JdbcMessageOutbox.class);
        inbox = mock(JdbcMessageInbox.class);
        events = new TradeEvents(new ObjectMapper());
        txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new SeckillService(store, redisStock, orderStore, orderService, checkout, outbox, inbox,
                events, new ObjectMapper(), txManager);
    }

    private static SeckillStore.Campaign activeCampaign() {
        Instant now = Instant.now();
        return new SeckillStore.Campaign("camp-1", 101L, 1990L, 50, 2,
                now.minusSeconds(60), now.plusSeconds(3600), "ACTIVE");
    }

    private static SeckillStore.Request acceptedRequest(String orderNo) {
        return new SeckillStore.Request("req-1", "camp-1", 10L, 101L, 1, 20L,
                "idem-1", "hash-1", orderNo, "ACCEPTED", null, false,
                OffsetDateTime.now(ZoneOffset.ofHours(8)));
    }

    private MessageEvent seckillEvent(String orderNo) {
        var payload = new TradeEvents.SeckillOrderRequested("req-1", "camp-1", orderNo, "10", 20L,
                "101", 1, 1990L, "hash-1");
        return events.encode(TradeEvents.SECKILL_ORDER, orderNo, "trace-sk", payload);
    }

    @Test
    void createCampaignWarmsRedisOnlyAfterDbTransactionCommits() {
        when(store.findCampaign("camp-new")).thenReturn(activeCampaign());
        var cmd = new SeckillService.CreateCampaignCommand("camp-new", "101", 1990L, 50, 2,
                Instant.now().minusSeconds(10), Instant.now().plusSeconds(3600));

        service.createCampaign(cmd);

        InOrder order = inOrder(store, txManager, redisStock);
        order.verify(store).insertCampaign(eq("camp-new"), eq(101L), eq(1990L), eq(50), eq(2), any(), any());
        order.verify(txManager).commit(any());
        order.verify(redisStock).warmup(eq("camp-new"), eq(101L), eq(50), any(Duration.class));
    }

    @Test
    void receiveSkipsImmediatelyWhenInboxAlreadyConsumed() {
        var msg = seckillEvent("ord-dup");
        when(inbox.isConsumed(TradeEvents.SECKILL_ORDER_GROUP, msg.eventId())).thenReturn(true);

        service.receive(TradeEvents.SECKILL_ORDER, msg);

        verify(checkout, never()).resolveOrderBasis(anyLong(), anyLong(), anyList());
        verify(inbox, never()).consumeOnce(anyString(), any(), any());
        verify(orderService, never()).reserveSeckillSynchronously(anyLong(), anyString(), anyList(), anyList(), anyString());
    }

    @Test
    void receivePreparesOutsideTxThenConsumesShortTxThenReservesAfterCommit() {
        var msg = seckillEvent("ord-ok");
        when(inbox.isConsumed(TradeEvents.SECKILL_ORDER_GROUP, msg.eventId())).thenReturn(false);
        when(store.findByOrderNo("ord-ok")).thenReturn(acceptedRequest("ord-ok"));
        var line = new ProductQuote.Line("101", "1", "秒杀面粉", "5kg", 5000L, 3990L, 1L, 1L);
        when(checkout.resolveOrderBasis(eq(10L), eq(20L), anyList()))
                .thenReturn(new CheckoutQuoteService.ResolvedOrderBasis("{}",
                        List.of(new CheckoutQuoteService.ResolvedItem(line, 1)), "FREIGHT_V1"));
        when(orderStore.takeQuota(10L)).thenReturn(true);
        when(orderService.syncReserveEnabled()).thenReturn(true);
        doAnswer(inv -> {
            ((Runnable) inv.getArgument(2)).run();
            return true;
        }).when(inbox).consumeOnce(eq(TradeEvents.SECKILL_ORDER_GROUP), eq(msg.eventId()), any());

        service.receive(TradeEvents.SECKILL_ORDER, msg);

        InOrder order = inOrder(checkout, inbox, orderStore, orderService);
        order.verify(checkout).resolveOrderBasis(eq(10L), eq(20L), anyList());
        order.verify(inbox).consumeOnce(eq(TradeEvents.SECKILL_ORDER_GROUP), eq(msg.eventId()), any());
        order.verify(orderStore).createSeckill(eq("ord-ok"), eq(10L), anyString(), anyString(),
                eq("camp-1"), anyString(), anyString(), eq(1990L), eq(1000L), eq(2990L), eq(5000L));
        order.verify(orderService).reserveSeckillSynchronously(eq(10L), eq("ord-ok"), anyList(), anyList(), eq("trace-sk"));
    }

    @Test
    void receiveMarksFailedOnDeterministicBusinessErrorWithoutThrowingToBroker() {
        var msg = seckillEvent("ord-det");
        when(inbox.isConsumed(TradeEvents.SECKILL_ORDER_GROUP, msg.eventId())).thenReturn(false);
        when(store.findByOrderNo("ord-det")).thenReturn(acceptedRequest("ord-det"));
        when(checkout.resolveOrderBasis(eq(10L), eq(20L), anyList()))
                .thenThrow(new BusinessException(ErrorCode.PRODUCT_UNAVAILABLE));
        doAnswer(inv -> {
            ((Runnable) inv.getArgument(2)).run();
            return true;
        }).when(inbox).consumeOnce(eq(TradeEvents.SECKILL_ORDER_GROUP), eq(msg.eventId()), any());

        service.receive(TradeEvents.SECKILL_ORDER, msg);

        verify(store).markTerminalByOrderNo("ord-det", "FAILED", ErrorCode.PRODUCT_UNAVAILABLE.name());
        verify(orderStore, never()).createSeckill(anyString(), anyLong(), anyString(), anyString(),
                anyString(), anyString(), anyString(), anyLong(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void receivePropagatesTransientDependencyErrorForBrokerRetry() {
        var msg = seckillEvent("ord-retry");
        when(inbox.isConsumed(TradeEvents.SECKILL_ORDER_GROUP, msg.eventId())).thenReturn(false);
        when(store.findByOrderNo("ord-retry")).thenReturn(acceptedRequest("ord-retry"));
        when(checkout.resolveOrderBasis(eq(10L), eq(20L), anyList()))
                .thenThrow(new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.receive(TradeEvents.SECKILL_ORDER, msg));

        assertEquals(ErrorCode.DEPENDENCY_UNAVAILABLE.name(), error.getBusinessCode());
        verify(inbox, never()).consumeOnce(anyString(), any(), any());
        verify(store, never()).markTerminalByOrderNo(anyString(), anyString(), anyString());
    }

    @Test
    void submitDoesNotReleaseRedisWhenCommittedRowExistsInMysql() {
        when(store.findByIdempotency(10L, "idem-committed")).thenReturn(null);
        when(store.findCampaign("camp-1")).thenReturn(activeCampaign());
        when(redisStock.deduct("camp-1", 101L, 1, 10L, 2)).thenReturn(SeckillRedisStock.DeductResult.OK);
        doThrow(new QueryTimeoutException("commit ack lost"))
                .when(store).insertRequest(anyString(), anyString(), anyLong(), anyLong(), anyInt(),
                        anyLong(), anyString(), anyString(), anyString());
        when(store.findByOrderNo(anyString())).thenReturn(acceptedRequest("ord-already-in-db"));

        var result = service.submit(10L, "idem-committed", "camp-1", 20L, 1);

        assertTrue(result.created());
        assertEquals("ord-already-in-db", result.data().orderNo());
        verify(redisStock, never()).release(anyString(), anyLong(), anyInt(), anyLong(), anyString());
    }

    @Test
    void submitDoesNotReleaseRedisWhenMysqlLookupFailsAfterWriteError() {
        when(store.findByIdempotency(10L, "idem-uncertain")).thenReturn(null);
        when(store.findCampaign("camp-1")).thenReturn(activeCampaign());
        when(redisStock.deduct("camp-1", 101L, 1, 10L, 2)).thenReturn(SeckillRedisStock.DeductResult.OK);
        doThrow(new QueryTimeoutException("write timeout"))
                .when(store).insertRequest(anyString(), anyString(), anyLong(), anyLong(), anyInt(),
                        anyLong(), anyString(), anyString(), anyString());
        when(store.findByOrderNo(anyString())).thenThrow(new QueryTimeoutException("read timeout"));

        assertThrows(BusinessException.class,
                () -> service.submit(10L, "idem-uncertain", "camp-1", 20L, 1));
        verify(redisStock, never()).release(anyString(), anyLong(), anyInt(), anyLong(), anyString());
    }

    @Test
    void submitReleasesRedisOnlyWhenMysqlConfirmsNeitherOrderNorIdempotencyExists() {
        when(store.findByIdempotency(10L, "idem-absent")).thenReturn(null).thenReturn(null);
        when(store.findCampaign("camp-1")).thenReturn(activeCampaign());
        when(redisStock.deduct("camp-1", 101L, 1, 10L, 2)).thenReturn(SeckillRedisStock.DeductResult.OK);
        doThrow(new QueryTimeoutException("rollback"))
                .when(store).insertRequest(anyString(), anyString(), anyLong(), anyLong(), anyInt(),
                        anyLong(), anyString(), anyString(), anyString());
        when(store.findByOrderNo(anyString())).thenReturn(null);

        assertThrows(BusinessException.class,
                () -> service.submit(10L, "idem-absent", "camp-1", 20L, 1));
        verify(redisStock).release(eq("camp-1"), eq(101L), eq(1), eq(10L), anyString());
    }
}
