package com.dong.flourshop.inventory.stock;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.product.service.SkuService;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StockBatchServiceTests {

    private static PlatformTransactionManager stubTx() {
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        return tm;
    }

    @Test
    void stockBatchServiceValidatesShelfLifeAndEnforcesReceiptIdempotency() {
        StockBatchStore store = mock(StockBatchStore.class);
        SkuService skuService = mock(SkuService.class);
        var service = new StockBatchService(store, skuService, stubTx());

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        var tooLong = new StockBatchInput("10", "WH-SH-01", "B-001",
                today.toString(), today.plusDays(365).toString(), 50);
        when(skuService.shelfLifeDays(10L)).thenReturn(180);

        assertThatThrownBy(() -> service.receive(1L, "idem-key-00000001", tooLong))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("INVALID_BATCH_DATES");

        var valid = new StockBatchInput("10", "WH-SH-01", "B-002",
                today.minusDays(5).toString(), today.plusDays(120).toString(), 100);
        when(skuService.shelfLifeDays(10L)).thenReturn(180);
        when(store.findRequest(1L, "idem-key-00000002")).thenReturn(null);
        when(store.lockRequest(1L, "idem-key-00000002"))
                .thenReturn(new StockBatchStore.ReceiptBinding("hash", null));
        when(store.insertBatch(eq(10L), eq("WH-SH-01"), eq("B-002"), any(), any(), eq(100)))
                .thenReturn(901L);

        StockBatchService.Receipt created = service.receive(1L, "idem-key-00000002", valid);
        assertThat(created.replayed()).isFalse();
        assertThat(created.batch().batchId()).isEqualTo("901");
        assertThat(created.batch().available()).isEqualTo(100L);
        verify(store).addSkuStock(10L, "WH-SH-01", 100);
        verify(store).insertLedger(901L, 1L, 100);
        verify(store).completeRequest(1L, "idem-key-00000002", 901L);

        when(store.findRequest(1L, "idem-key-00000002"))
                .thenReturn(new StockBatchStore.ReceiptBinding("different-hash", 901L));
        assertThatThrownBy(() -> service.receive(1L, "idem-key-00000002", valid))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("IDEMPOTENCY_CONFLICT");
    }
}
