package com.dong.flourshop.cart;

import com.dong.flourshop.cart.cache.CartCache;
import com.dong.flourshop.cart.cache.CartCacheInvalidation;
import com.dong.flourshop.cart.repository.CartOperationsRepository;
import com.dong.flourshop.cart.repository.CartRepository;
import com.dong.flourshop.cart.service.CartDeductionService;
import com.dong.flourshop.cart.service.CartProductCatalog;
import com.dong.flourshop.cart.service.CartService;
import com.dong.flourshop.cart.service.CartWrites;
import com.dong.flourshop.cart.vo.CartItem;
import com.dong.flourshop.common.checkout.CartDeduction;
import com.dong.flourshop.common.checkout.PurchaseItems;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.product.service.ProductQueryService;
import com.dong.flourshop.product.vo.CartSkuVO;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CartDomainTests {

    private static PlatformTransactionManager stubTx() {
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        return tm;
    }

    private static String newUuidV7() {
        long msb = (Instant.now().toEpochMilli() << 16) | 0x7000L | 0x0123L;
        long lsb = 0x8000_0000_0000_0001L;
        return new UUID(msb, lsb).toString();
    }

    @Test
    void cartServicePutEnforcesSkuLimitAndEnqueuesInvalidation() {
        CartRepository repo = mock(CartRepository.class);
        CartOperationsRepository ops = mock(CartOperationsRepository.class);
        ProductQueryService productQuery = mock(ProductQueryService.class);
        CartCache cache = new CartCache((org.springframework.data.redis.core.StringRedisTemplate) null);
        CartCacheInvalidation invalidation = mock(CartCacheInvalidation.class);
        var writes = new CartWrites(repo, ops, stubTx());
        var service = new CartService(repo, ops, new CartProductCatalog(productQuery), cache, invalidation, writes);

        when(productQuery.cartMetadata(List.of(10L)))
                .thenReturn(List.of(new CartSkuVO("10", "高筋粉", "5kg", 3500L, 5000)));
        when(ops.isRetired(1L)).thenReturn(false);
        when(repo.quantity(1L, 10L)).thenReturn(0);
        when(repo.size(1L)).thenReturn(20);

        // Limit 20 reached
        assertThatThrownBy(() -> service.put(1L, 10L, 2, null))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("CART_LIMIT_EXCEEDED");

        when(repo.size(1L)).thenReturn(3);
        CartItem added = service.put(1L, 10L, 2, null);
        assertThat(added.skuId()).isEqualTo("10");
        assertThat(added.quantity()).isEqualTo(2);
        assertThat(added.availableForSale()).isTrue();
        verify(repo).put(1L, 10L, 2);
        verify(invalidation).enqueue(1L);
    }

    @Test
    void cartServiceAdjustReplaysUuidV7ReceiptAndRejectsConflict() {
        CartRepository repo = mock(CartRepository.class);
        CartOperationsRepository ops = mock(CartOperationsRepository.class);
        ProductQueryService productQuery = mock(ProductQueryService.class);
        CartCache cache = new CartCache((org.springframework.data.redis.core.StringRedisTemplate) null);
        CartCacheInvalidation invalidation = mock(CartCacheInvalidation.class);
        var writes = new CartWrites(repo, ops, stubTx());
        var service = new CartService(repo, ops, new CartProductCatalog(productQuery), cache, invalidation, writes);

        String reqId = newUuidV7();
        when(ops.receipt(5L, reqId)).thenReturn(new CartOperationsRepository.Receipt("different-fp", 4));
        assertThatThrownBy(() -> service.adjust(5L, 10L, 1, reqId))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("IDEMPOTENCY_CONFLICT");

        // Non-v7 UUID rejected with VALIDATION_ERROR
        assertThatThrownBy(() -> service.adjust(5L, 10L, 1, UUID.randomUUID().toString()))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("VALIDATION_ERROR");
    }

    @Test
    void cartDeductionIsIdempotentAndDetectsFingerprintMismatch() {
        CartRepository repo = mock(CartRepository.class);
        CartOperationsRepository ops = mock(CartOperationsRepository.class);
        CartCacheInvalidation invalidation = mock(CartCacheInvalidation.class);
        var writes = new CartWrites(repo, ops, stubTx());
        var service = new CartDeductionService(repo, ops, invalidation, writes);

        UUID orderNo = UUID.randomUUID();
        var cmd = new CartDeduction(orderNo, "9", List.of(new PurchaseItems.Item("10", 2)));
        String fp = cmd.fingerprint();

        when(ops.isRetired(9L)).thenReturn(false);
        when(repo.quantity(9L, 10L)).thenReturn(3);
        service.apply(cmd);

        verify(repo).insertDeduction(orderNo.toString(), fp);
        verify(repo).deductQuantity(9L, 10L, 2);
        verify(invalidation).enqueue(9L);

        // Replay with mismatched fingerprint -> IDEMPOTENCY_CONFLICT
        doThrow(new DuplicateKeyException("pk")).when(repo).insertDeduction(eq(orderNo.toString()), anyString());
        when(repo.deductionFingerprint(orderNo.toString())).thenReturn("other-fingerprint");
        assertThatThrownBy(() -> service.apply(cmd))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("IDEMPOTENCY_CONFLICT");
        verify(repo, never()).deductQuantity(eq(9L), eq(10L), eq(99));
    }
}
