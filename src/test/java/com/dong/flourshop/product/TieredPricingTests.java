package com.dong.flourshop.product;

import com.dong.flourshop.common.auth.CustomerTierProvider;
import com.dong.flourshop.common.checkout.ProductQuote;
import com.dong.flourshop.common.checkout.PurchaseItems;
import com.dong.flourshop.product.cache.ProductCacheKeys;
import com.dong.flourshop.product.cache.ProductDetailCache;
import com.dong.flourshop.product.entity.ProductEntity;
import com.dong.flourshop.product.entity.SkuEntity;
import com.dong.flourshop.product.mapper.ProductMapper;
import com.dong.flourshop.product.mapper.SkuMapper;
import com.dong.flourshop.product.service.ProductQueryService;
import com.dong.flourshop.product.service.SkuTierPriceRepository;
import com.dong.flourshop.product.vo.ProductCreatedVO;
import com.dong.flourshop.product.vo.ProductSummaryVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TieredPricingTests {

    private static PlatformTransactionManager stubTx() {
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        return tm;
    }

    @Test
    void anonymousRequestsMaskPricesWhenConfiguredAndCacheKeysIsolateByTier() {
        ProductMapper products = mock(ProductMapper.class);
        SkuMapper skus = mock(SkuMapper.class);
        SkuTierPriceRepository tierPrices = mock(SkuTierPriceRepository.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenReturn(ops);

        var cache = new ProductDetailCache(redis, new ObjectMapper());
        var service = new ProductQueryService(products, skus, tierPrices, stubTx(), cache, true);

        // List masks minPriceFen for anonymous users
        when(products.countPublicProducts(any())).thenReturn(1L);
        when(products.selectPublicProducts(any(), anyLong())).thenReturn(List.of(
                new ProductSummaryVO("1", "高筋粉", "https://cdn.example.com/a.jpg", 12000L, "ON_SALE")));

        var anonList = service.list(null, null, null, "1", "10", false, null);
        assertThat(anonList.items().get(0).minPriceFen()).isNull();
        assertThat(anonList.items().get(0).priceHidden()).isTrue();

        var vipList = service.list(null, null, null, "1", "10", true, CustomerTierProvider.VIP);
        assertThat(vipList.items().get(0).minPriceFen()).isEqualTo(12000L);

        // Detail uses separate Redis cache keys for ANON vs WHOLESALE
        var product = new ProductEntity();
        product.setId(5L);
        product.setCategoryId(1L);
        product.setName("高筋面包粉");
        product.setBrand("金沙河");
        product.setGlutenType("HIGH");
        product.setUsageText("烘焙");
        product.setIngredients("小麦粉");
        product.setStorage("干燥");
        product.setShelfLifeDays(180);
        product.setImageUrl("https://cdn.example.com/a.jpg");
        product.setStatus("ON_SALE");
        product.setVersion(1L);

        var sku = new SkuEntity();
        sku.setId(50L);
        sku.setProductId(5L);
        sku.setSkuCode("FLOUR-25KG");
        sku.setSpecName("25kg");
        sku.setWeightGram(25000L);
        sku.setPriceFen(12000L);
        sku.setEnabled(true);
        sku.setVersion(1L);

        when(products.selectVisibleById(5L)).thenReturn(product);
        when(skus.selectEnabledByProduct(5L)).thenReturn(List.of(sku));
        when(tierPrices.findPrices(List.of(50L), CustomerTierProvider.WHOLESALE)).thenReturn(Map.of(50L, 9800L));

        ProductCreatedVO anonDetail = service.detail("5", false, null);
        assertThat(anonDetail.skus().get(0).priceFen()).isNull();
        assertThat(anonDetail.skus().get(0).priceHidden()).isTrue();
        verify(ops).get(ProductCacheKeys.detail(5L, CustomerTierProvider.ANONYMOUS));

        ProductCreatedVO wholesaleDetail = service.detail("5", true, CustomerTierProvider.WHOLESALE);
        assertThat(wholesaleDetail.skus().get(0).priceFen()).isEqualTo(9800L);
        assertThat(wholesaleDetail.customerTier()).isEqualTo(CustomerTierProvider.WHOLESALE);
        verify(ops).get(ProductCacheKeys.detail(5L, CustomerTierProvider.WHOLESALE));

        // Cache invalidation key expansion covers base + all tiers in same hash slot
        assertThat(ProductCacheKeys.allKeysFor(ProductCacheKeys.detail(5L)))
                .containsExactly(
                        "product:detail:{5}",
                        "product:detail:{5}:ANON",
                        "product:detail:{5}:RETAIL",
                        "product:detail:{5}:VIP",
                        "product:detail:{5}:WHOLESALE");
    }

    @Test
    void quoteAppliesWholesaleTierPriceOverrideAuthoritatively() {
        ProductMapper products = mock(ProductMapper.class);
        SkuMapper skus = mock(SkuMapper.class);
        SkuTierPriceRepository tierPrices = mock(SkuTierPriceRepository.class);
        var cache = new ProductDetailCache((StringRedisTemplate) null, new ObjectMapper());
        var service = new ProductQueryService(products, skus, tierPrices, stubTx(), cache, true);

        when(skus.selectQuoteLines(anyList())).thenReturn(List.of(
                new ProductQuote.Line("50", "5", "高筋粉", "25kg", 25000L, 12000L, 1L, 1L)));
        when(tierPrices.findPrices(eq(List.of(50L)), eq(CustomerTierProvider.WHOLESALE)))
                .thenReturn(Map.of(50L, 9800L));

        ProductQuote retail = service.quote(List.of(new PurchaseItems.Item("50", 2)), CustomerTierProvider.RETAIL);
        assertThat(retail.lines().get(0).unitPriceFen()).isEqualTo(12000L);

        ProductQuote wholesale = service.quote(List.of(new PurchaseItems.Item("50", 2)), CustomerTierProvider.WHOLESALE);
        assertThat(wholesale.lines().get(0).unitPriceFen()).isEqualTo(9800L);
    }
}
