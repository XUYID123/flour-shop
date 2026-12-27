package com.dong.flourshop.admin;

import com.dong.flourshop.common.auth.UserPermissionSnapshot;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.infrastructure.security.RbacModels;
import com.dong.flourshop.infrastructure.security.RbacPolicyEvaluator;
import com.dong.flourshop.product.cache.ProductCacheInvalidationOutbox;
import com.dong.flourshop.product.cache.ProductDetailCache;
import com.dong.flourshop.product.dto.ProductListQuery;
import com.dong.flourshop.product.mapper.ProductMapper;
import com.dong.flourshop.product.mapper.SkuMapper;
import com.dong.flourshop.product.service.AdminProductService;
import com.dong.flourshop.product.service.ProductQueryService;
import com.dong.flourshop.product.service.SkuTierPriceRepository;
import com.dong.flourshop.product.vo.ProductSummaryVO;
import com.dong.flourshop.user.service.AdminUserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminWebApiTests {

    private static PlatformTransactionManager stubTx() {
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        return tm;
    }

    @Test
    void rbacDeniesOrdinaryUserAndAllowsAdminOnAllAdminWebEndpoints() {
        List<RbacModels.Rule> rules = List.of(
                new RbacModels.Rule("auth-me",
                        new RbacModels.Endpoint(Set.of("GET"), List.of("/api/v1/auth/me")),
                        Set.of("order:read:own", "order:read:any"), RbacModels.Match.ANY),
                new RbacModels.Rule("user-admin-read",
                        new RbacModels.Endpoint(Set.of("GET"), List.of("/api/v1/admin/users")),
                        Set.of("user:read:any"), RbacModels.Match.ALL),
                new RbacModels.Rule("user-admin-tier-write",
                        new RbacModels.Endpoint(Set.of("PUT"), List.of("/api/v1/admin/users/{userId}/tier")),
                        Set.of("user:tier:write"), RbacModels.Match.ALL),
                new RbacModels.Rule("product-admin-read",
                        new RbacModels.Endpoint(Set.of("GET"), List.of("/api/v1/admin/products", "/api/v1/admin/products/{productId}")),
                        Set.of("product:read:any"), RbacModels.Match.ALL),
                new RbacModels.Rule("product-admin-write",
                        new RbacModels.Endpoint(Set.of("PUT"), List.of("/api/v1/admin/skus/{skuId}/tier-prices")),
                        Set.of("product:write"), RbacModels.Match.ALL),
                new RbacModels.Rule("inventory-admin-read",
                        new RbacModels.Endpoint(Set.of("GET"), List.of("/api/v1/admin/inventory/skus", "/api/v1/admin/inventory/batches")),
                        Set.of("inventory:read"), RbacModels.Match.ALL),
                new RbacModels.Rule("dashboard-admin-read",
                        new RbacModels.Endpoint(Set.of("GET"), List.of("/api/v1/admin/dashboard/summary")),
                        Set.of("dashboard:read"), RbacModels.Match.ALL)
        );
        RbacPolicyEvaluator evaluator = new RbacPolicyEvaluator(List.of(), rules);

        UserPermissionSnapshot buyer = new UserPermissionSnapshot("2", true,
                Set.of("cart:write:own", "order:create", "order:read:own", "address:write:own"));
        UserPermissionSnapshot admin = new UserPermissionSnapshot("1", true,
                Set.of("user:read:any", "user:tier:write", "product:read:any", "product:write",
                        "inventory:read", "dashboard:read", "order:read:any"));

        // Both buyer and admin can call /api/v1/auth/me
        assertThat(evaluator.isAllowed(buyer, "GET", "/api/v1/auth/me")).isTrue();
        assertThat(evaluator.isAllowed(admin, "GET", "/api/v1/auth/me")).isTrue();

        // Buyer MUST be denied on every admin-web endpoint
        assertThat(evaluator.isAllowed(buyer, "GET", "/api/v1/admin/users")).isFalse();
        assertThat(evaluator.isAllowed(buyer, "PUT", "/api/v1/admin/users/2/tier")).isFalse();
        assertThat(evaluator.isAllowed(buyer, "GET", "/api/v1/admin/products")).isFalse();
        assertThat(evaluator.isAllowed(buyer, "GET", "/api/v1/admin/products/10")).isFalse();
        assertThat(evaluator.isAllowed(buyer, "PUT", "/api/v1/admin/skus/10/tier-prices")).isFalse();
        assertThat(evaluator.isAllowed(buyer, "GET", "/api/v1/admin/inventory/skus")).isFalse();
        assertThat(evaluator.isAllowed(buyer, "GET", "/api/v1/admin/inventory/batches")).isFalse();
        assertThat(evaluator.isAllowed(buyer, "GET", "/api/v1/admin/dashboard/summary")).isFalse();

        // Admin MUST be allowed on every admin-web endpoint
        assertThat(evaluator.isAllowed(admin, "GET", "/api/v1/admin/users")).isTrue();
        assertThat(evaluator.isAllowed(admin, "PUT", "/api/v1/admin/users/2/tier")).isTrue();
        assertThat(evaluator.isAllowed(admin, "GET", "/api/v1/admin/products")).isTrue();
        assertThat(evaluator.isAllowed(admin, "GET", "/api/v1/admin/products/10")).isTrue();
        assertThat(evaluator.isAllowed(admin, "PUT", "/api/v1/admin/skus/10/tier-prices")).isTrue();
        assertThat(evaluator.isAllowed(admin, "GET", "/api/v1/admin/inventory/skus")).isTrue();
        assertThat(evaluator.isAllowed(admin, "GET", "/api/v1/admin/inventory/batches")).isTrue();
        assertThat(evaluator.isAllowed(admin, "GET", "/api/v1/admin/dashboard/summary")).isTrue();
    }

    @Test
    void anonymousPriceSortFallsBackToDefaultWhenPriceHidingEnabled() {
        ProductMapper products = mock(ProductMapper.class);
        SkuMapper skus = mock(SkuMapper.class);
        var cache = new ProductDetailCache((StringRedisTemplate) null, new ObjectMapper());
        var service = new ProductQueryService(products, skus, (SkuTierPriceRepository) null, stubTx(), cache, true);

        when(products.countPublicProducts(any())).thenReturn(1L);
        when(products.selectPublicProducts(any(), anyLong())).thenReturn(List.of(
                new ProductSummaryVO("1", "高筋粉", "https://cdn.example.com/a.jpg", 12000L, "ON_SALE")));

        service.list(null, null, "PRICE_ASC", "1", "10", false, null);

        ArgumentCaptor<ProductListQuery> captor = ArgumentCaptor.forClass(ProductListQuery.class);
        verify(products).selectPublicProducts(captor.capture(), anyLong());
        assertThat(captor.getValue().sort()).isEqualTo(ProductListQuery.Sort.DEFAULT);
    }

    @Test
    void tierPriceAndUserTierValidationRejectsInvalidValues() {
        AdminProductService productService = new AdminProductService(
                mock(JdbcClient.class), mock(SkuTierPriceRepository.class),
                mock(ProductCacheInvalidationOutbox.class), stubTx());

        assertThatThrownBy(() -> productService.updateSkuTierPrices(1L, Map.of("BOGUS", 1000L)))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("VALIDATION_ERROR");

        assertThatThrownBy(() -> productService.updateSkuTierPrices(1L, Map.of("VIP", 0L)))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("VALIDATION_ERROR");

        AdminUserService userService = new AdminUserService(mock(JdbcClient.class));
        assertThatThrownBy(() -> userService.updateTier(1L, "PLATINUM"))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("VALIDATION_ERROR");
    }
}
