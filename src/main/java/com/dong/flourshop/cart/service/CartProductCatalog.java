package com.dong.flourshop.cart.service;

import com.dong.flourshop.cart.repository.CartRepository.Entry;
import com.dong.flourshop.cart.vo.CartItem;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.product.service.ProductQueryService;
import com.dong.flourshop.product.vo.CartSkuVO;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 单体本地商品目录适配器：直接调用 product.ProductQueryService.cartMetadata。
 */
@Component
public class CartProductCatalog {
    private final ProductQueryService productQuery;

    public CartProductCatalog(ProductQueryService productQuery) {
        this.productQuery = productQuery;
    }

    public Map<String, CartSkuVO> metadata(List<Long> ids) {
        List<CartSkuVO> fetched = productQuery.cartMetadata(ids);
        if (fetched == null) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }
        Set<String> requested = Set.copyOf(ids.stream().map(Object::toString).toList());
        Map<String, CartSkuVO> byId = new HashMap<>();
        for (var sku : fetched) {
            if (sku == null || sku.skuId() == null || !requested.contains(sku.skuId())
                    || sku.productName() == null || sku.specName() == null
                    || sku.priceFen() < 0 || sku.weightGram() <= 0
                    || byId.putIfAbsent(sku.skuId(), sku) != null) {
                throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
            }
        }
        return byId;
    }

    public CartSkuVO requireAvailable(long skuId) {
        var sku = metadata(List.of(skuId)).get(Long.toString(skuId));
        if (sku == null) {
            throw new BusinessException(ErrorCode.SKU_NOT_FOUND);
        }
        return sku;
    }

    public List<CartItem> enrich(List<Entry> entries) {
        if (entries.isEmpty()) {
            return List.of();
        }
        final Map<String, CartSkuVO> skus;
        try {
            skus = metadata(entries.stream().map(Entry::skuId).toList());
        } catch (BusinessException failure) {
            if (!ErrorCode.DEPENDENCY_UNAVAILABLE.name().equals(failure.getBusinessCode())) {
                throw failure;
            }
            return entries.stream().map(entry -> item(entry.skuId(), entry.quantity(), null, "UNKNOWN")).toList();
        }
        return entries.stream()
                .map(entry -> item(entry.skuId(), entry.quantity(), skus.get(Long.toString(entry.skuId())), "UNAVAILABLE"))
                .toList();
    }

    public CartItem item(long skuId, int quantity, CartSkuVO sku, String missingState) {
        String id = Long.toString(skuId);
        return sku == null
                ? new CartItem(id, quantity, null, null, null, null, false, missingState)
                : new CartItem(id, quantity, sku.productName(), sku.specName(),
                        sku.priceFen(), sku.weightGram(), true, "AVAILABLE");
    }
}
