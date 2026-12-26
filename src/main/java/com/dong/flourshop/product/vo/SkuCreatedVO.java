package com.dong.flourshop.product.vo;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record SkuCreatedVO(String skuId, String productId, String skuCode, String specName,
                           long weightGram, Long priceFen, boolean enabled,
                           Long estimatedStock, long version, Boolean priceHidden) {
    public SkuCreatedVO(String skuId, String productId, String skuCode, String specName,
                        long weightGram, long priceFen, boolean enabled,
                        Long estimatedStock, long version) {
        this(skuId, productId, skuCode, specName, weightGram, priceFen, enabled, estimatedStock, version, null);
    }
}
