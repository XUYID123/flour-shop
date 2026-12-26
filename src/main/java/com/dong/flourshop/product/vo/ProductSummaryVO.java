package com.dong.flourshop.product.vo;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProductSummaryVO(String productId, String name, String imageUrl, Long minPriceFen,
                               String status, Boolean priceHidden) {
    public ProductSummaryVO(String productId, String name, String imageUrl, long minPriceFen, String status) {
        this(productId, name, imageUrl, minPriceFen, status, null);
    }
}
