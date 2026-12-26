package com.dong.flourshop.product.vo;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProductCreatedVO(String productId, String categoryId, String name, String brand,
                               String glutenType, String usageText, String ingredients, String storage,
                               int shelfLifeDays, String imageUrl, String status, long version,
                               List<SkuCreatedVO> skus, String customerTier) {
    public ProductCreatedVO(String productId, String categoryId, String name, String brand,
                            String glutenType, String usageText, String ingredients, String storage,
                            int shelfLifeDays, String imageUrl, String status, long version,
                            List<SkuCreatedVO> skus) {
        this(productId, categoryId, name, brand, glutenType, usageText, ingredients, storage,
                shelfLifeDays, imageUrl, status, version, skus, null);
    }
}
