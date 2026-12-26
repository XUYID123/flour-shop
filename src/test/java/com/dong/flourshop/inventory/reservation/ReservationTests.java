package com.dong.flourshop.inventory.reservation;

import com.dong.flourshop.infrastructure.messaging.JdbcMessageInbox;
import com.dong.flourshop.infrastructure.messaging.JdbcMessageOutbox;
import com.dong.flourshop.infrastructure.messaging.TradeEvents;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReservationTests {

    private static PlatformTransactionManager stubTx() {
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        return tm;
    }

    @Test
    void reserveSyncAllocatesFefoAcrossBatchesAndRejectsShortage() {
        ReservationStore store = mock(ReservationStore.class);
        JdbcMessageInbox inbox = mock(JdbcMessageInbox.class);
        JdbcMessageOutbox outbox = mock(JdbcMessageOutbox.class);
        var commands = new ReservationCommands(store, new TradeEvents(new ObjectMapper()), inbox, outbox, stubTx());

        var items = List.of(new TradeEvents.Item("10", 5));
        String hash = TradeEvents.requestHash(TradeEvents.WAREHOUSE, items);
        var req = new ReservationViews.ReserveRequest("ORD-101", TradeEvents.WAREHOUSE,
                List.of(new ReservationViews.ReserveItem("10", 5)), hash);

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        var earlierBatch = new ReservationStore.Batch(1L, "B-EARLY", 3, today.plusDays(10), "SELLABLE");
        var laterBatch = new ReservationStore.Batch(2L, "B-LATE", 10, today.plusDays(60), "SELLABLE");

        when(store.lock("ORD-101")).thenReturn(new ReservationStore.Reservation("PENDING", null, null));
        when(store.lockStock(10L)).thenReturn(13L);
        when(store.sellableBatches(eq(10L), any())).thenReturn(List.of(earlierBatch, laterBatch));

        ReservationViews.ReserveResult ok = commands.reserveSync(req);
        assertThat(ok.reservationState()).isEqualTo("RESERVED");
        assertThat(ok.allocations()).containsExactly(
                new ReservationViews.ReservedBatch("10", "1", "B-EARLY", 3),
                new ReservationViews.ReservedBatch("10", "2", "B-LATE", 2));
        verify(store).reserveSku(10L, 5);
        verify(store).reserveBatch("ORD-101", 10L, earlierBatch, 3);
        verify(store).reserveBatch("ORD-101", 10L, laterBatch, 2);
        verify(store).update("ORD-101", "RESERVED", hash, null);

        ReservationStore shortStore = mock(ReservationStore.class);
        var shortCommands = new ReservationCommands(shortStore, new TradeEvents(new ObjectMapper()), inbox, outbox, stubTx());
        when(shortStore.lock("ORD-102")).thenReturn(new ReservationStore.Reservation("PENDING", null, null));
        when(shortStore.lockStock(10L)).thenReturn(2L);
        var req2 = new ReservationViews.ReserveRequest("ORD-102", TradeEvents.WAREHOUSE,
                List.of(new ReservationViews.ReserveItem("10", 5)), hash);
        ReservationViews.ReserveResult rejected = shortCommands.reserveSync(req2);
        assertThat(rejected.reservationState()).isEqualTo("REJECTED");
        assertThat(rejected.failureCode()).isEqualTo("STOCK_NOT_ENOUGH");
        verify(shortStore, never()).reserveSku(anyLong(), anyInt());
    }

    @Test
    void asyncConfirmMovesReservedToCommittedAndEnqueuesOutbox() {
        ReservationStore store = mock(ReservationStore.class);
        JdbcMessageInbox inbox = mock(JdbcMessageInbox.class);
        JdbcMessageOutbox outbox = mock(JdbcMessageOutbox.class);
        var events = new TradeEvents(new ObjectMapper());
        var commands = new ReservationCommands(store, events, inbox, outbox, stubTx());

        doAnswer(inv -> {
            Runnable action = inv.getArgument(2);
            action.run();
            return true;
        }).when(inbox).consumeOnce(eq(TradeEvents.INVENTORY_GROUP), any(UUID.class), any(Runnable.class));

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        var batch = new ReservationStore.Batch(1L, "B-1", 5, today.plusDays(30), "SELLABLE");
        when(store.lock("ORD-200")).thenReturn(new ReservationStore.Reservation("RESERVED", "h", null));
        when(store.items("ORD-200")).thenReturn(List.of(new ReservationStore.Item(10L, 1L, 2)));
        when(store.lockStock(10L)).thenReturn(5L);
        when(store.lockBatch(10L, 1L)).thenReturn(batch);

        var msg = events.encode(TradeEvents.CONFIRM, "ORD-200", "trace-c1",
                new TradeEvents.Confirm("ORD-200", "PAY-200"));
        commands.receive(TradeEvents.CONFIRM, msg);

        verify(store).confirmBatch(eq("ORD-200"), any(), eq(batch));
        verify(store).confirm("ORD-200", "PAY-200");
        verify(outbox).enqueue(eq(TradeEvents.RESULT_TOPIC), eq(TradeEvents.CONFIRMED), eq("ORD-200"), any());
    }

    @Test
    void reservationQueriesComputesShippableStatus() {
        ReservationStore store = mock(ReservationStore.class);
        var queries = new ReservationQueries(store, stubTx());
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));

        when(store.find("ORD-300")).thenReturn(new ReservationStore.Reservation("CONFIRMED", "h", null));
        when(store.allocations("ORD-300")).thenReturn(List.of(
                new ReservationViews.BatchAllocation("10", "1", "B-1", 2, today.plusDays(15), "SELLABLE")));
        assertThat(queries.allocation("ORD-300").shippable()).isTrue();

        when(store.allocations("ORD-300")).thenReturn(List.of(
                new ReservationViews.BatchAllocation("10", "1", "B-1", 2, today, "SELLABLE")));
        assertThat(queries.allocation("ORD-300").shippable()).isFalse();
    }
}
