package com.dong.flourshop.product;

import com.dong.flourshop.common.checkout.ProductQuote;
import com.dong.flourshop.common.checkout.PurchaseItems;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.product.cache.ProductCacheInvalidationOutbox;
import com.dong.flourshop.product.cache.ProductCacheKeys;
import com.dong.flourshop.product.cache.ProductDetailCache;
import com.dong.flourshop.product.dto.ProductCreateRequest;
import com.dong.flourshop.product.dto.ProductSaleStatusRequest;
import com.dong.flourshop.product.entity.CategoryEntity;
import com.dong.flourshop.product.entity.ProductEntity;
import com.dong.flourshop.product.entity.SkuEntity;
import com.dong.flourshop.product.mapper.CategoryMapper;
import com.dong.flourshop.product.mapper.ProductMapper;
import com.dong.flourshop.product.mapper.SkuMapper;
import com.dong.flourshop.product.service.ProductQueryService;
import com.dong.flourshop.product.service.ProductSaleService;
import com.dong.flourshop.product.service.ProductService;
import com.dong.flourshop.product.service.SkuService;
import com.dong.flourshop.product.vo.ProductCreatedVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProductDomainTests {

    private static PlatformTransactionManager stubTx() {
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        return tm;
    }

    @Test
    void createProductValidatesCategoryAndHttpsImage() {
        ProductMapper products = mock(ProductMapper.class);
        CategoryMapper categories = mock(CategoryMapper.class);
        var service = new ProductService(products, categories);

        var cat = new CategoryEntity();
        cat.setId(1L);
        cat.setEnabled(true);
        when(categories.selectForShare(1L)).thenReturn(cat);
        doAnswer(inv -> {
            ProductEntity p = inv.getArgument(0);
            p.setId(101L);
            return 1;
        }).when(products).insert(any(ProductEntity.class));

        var valid = new ProductCreateRequest("1", "高筋面包粉", "金沙河",
                ProductCreateRequest.GlutenType.HIGH, "烘焙", "小麦粉", "阴凉干燥", 180,
                "https://cdn.example.com/flour.jpg");
        assertThat(valid.isImageUrlValid()).isTrue();
        ProductCreatedVO created = service.create(valid);
        assertThat(created.productId()).isEqualTo("101");
        assertThat(created.status()).isEqualTo("OFF_SHELF");
        assertThat(created.version()).isEqualTo(1L);

        var badUrl = new ProductCreateRequest("1", "高筋粉", "金沙河",
                ProductCreateRequest.GlutenType.HIGH, "烘焙", "小麦粉", "干燥", 180,
                "http://insecure.example.com/a.jpg");
        assertThat(badUrl.isImageUrlValid()).isFalse();
    }

    @Test
    void saleStatusEnforcesVersionCasEnabledSkuAndEnqueuesDoubleDelete() {
        ProductMapper products = mock(ProductMapper.class);
        CategoryMapper categories = mock(CategoryMapper.class);
        SkuMapper skus = mock(SkuMapper.class);
        ProductCacheInvalidationOutbox outbox = mock(ProductCacheInvalidationOutbox.class);
        var service = new ProductSaleService(products, categories, skus, outbox);

        var product = new ProductEntity();
        product.setId(5L);
        product.setCategoryId(1L);
        product.setShelfLifeDays(180);
        product.setStatus("OFF_SHELF");
        product.setVersion(1L);
        when(products.selectForUpdate(5L)).thenReturn(product);

        var cat = new CategoryEntity();
        cat.setId(1L);
        cat.setEnabled(true);
        when(categories.selectForShare(1L)).thenReturn(cat);

        // Version mismatch -> STATE_CONFLICT
        assertThatThrownBy(() -> service.changeStatus("5",
                new ProductSaleStatusRequest(ProductSaleStatusRequest.SaleStatus.ON_SALE, 2L)))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("STATE_CONFLICT");

        // No enabled SKU -> PRODUCT_NOT_READY
        when(skus.selectByProductForShare(5L)).thenReturn(List.of());
        assertThatThrownBy(() -> service.changeStatus("5",
                new ProductSaleStatusRequest(ProductSaleStatusRequest.SaleStatus.ON_SALE, 1L)))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("PRODUCT_NOT_READY");

        // Enabled SKU present -> version incremented & SALE_STATUS invalidation enqueued
        var sku = new SkuEntity();
        sku.setId(50L);
        sku.setProductId(5L);
        sku.setSkuCode("FLOUR-5KG");
        sku.setSpecName("5kg");
        sku.setWeightGram(5000L);
        sku.setPriceFen(3500L);
        sku.setEnabled(true);
        sku.setVersion(1L);
        when(skus.selectByProductForShare(5L)).thenReturn(List.of(sku));
        when(products.updateSaleStatus(5L, "ON_SALE", 1L)).thenReturn(1);

        ProductCreatedVO onSale = service.changeStatus("5",
                new ProductSaleStatusRequest(ProductSaleStatusRequest.SaleStatus.ON_SALE, 1L));
        assertThat(onSale.status()).isEqualTo("ON_SALE");
        assertThat(onSale.version()).isEqualTo(2L);
        verify(outbox).enqueue(5L, ProductCacheInvalidationOutbox.Type.SALE_STATUS);
    }

    @Test
    void queryServiceValidatesQuoteWeightLimitAndShelfLife() {
        ProductMapper products = mock(ProductMapper.class);
        SkuMapper skus = mock(SkuMapper.class);
        var cache = new ProductDetailCache((StringRedisTemplate) null, new ObjectMapper());
        var query = new ProductQueryService(products, skus, stubTx(), cache);
        var skuService = new SkuService(products, skus, mock(ProductCacheInvalidationOutbox.class));

        when(skus.selectQuoteLines(anyList())).thenReturn(List.of(
                new ProductQuote.Line("10", "1", "高筋粉", "25kg", 25_000L, 12_000L, 1L, 1L)));

        // 20 * 25kg = 500kg (allowed)
        ProductQuote ok = query.quote(List.of(new PurchaseItems.Item("10", 20)));
        assertThat(ok.lines()).hasSize(1);

        // 21 * 25kg = 525kg (> 500kg -> WEIGHT_LIMIT_EXCEEDED)
        assertThatThrownBy(() -> query.quote(List.of(new PurchaseItems.Item("10", 21))))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("WEIGHT_LIMIT_EXCEEDED");

        when(skus.selectShelfLifeDays(10L)).thenReturn(180);
        assertThat(skuService.shelfLifeDays(10L)).isEqualTo(180);
        when(skus.selectShelfLifeDays(999L)).thenReturn(null);
        assertThatThrownBy(() -> skuService.shelfLifeDays(999L))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("SKU_NOT_FOUND");
    }

    @SuppressWarnings("unchecked")
    @Test
    void productDetailCacheCachesNullAndFallsBackOnRedisError() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        var cache = new ProductDetailCache(redis, new ObjectMapper());
        AtomicInteger dbLoads = new AtomicInteger();

        // Negative cache hit avoids DB
        when(ops.get(ProductCacheKeys.detail(7L))).thenReturn("__NULL__");
        assertThat(cache.getOrLoad(7L, () -> {
            dbLoads.incrementAndGet();
            return null;
        })).isNull();
        assertThat(dbLoads.get()).isZero();

        // Miss with null writes short negative cache
        when(ops.get(ProductCacheKeys.detail(8L))).thenReturn(null);
        assertThat(cache.getOrLoad(8L, () -> null)).isNull();
        verify(ops).set(eq(ProductCacheKeys.detail(8L)), eq("__NULL__"), eq(Duration.ofMinutes(3)));

        // Redis outage degrades gracefully to DB
        when(ops.get(anyString())).thenThrow(new QueryTimeoutException("redis down"));
        var fallback = new ProductCreatedVO("9", "1", "中筋粉", "金沙河", "MEDIUM",
                "面条", "小麦粉", "干燥", 180, "https://cdn.example.com/a.jpg", "ON_SALE", 1L, List.of());
        assertThat(cache.getOrLoad(9L, () -> fallback)).isEqualTo(fallback);
    }
}
