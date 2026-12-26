package com.dong.flourshop.product.entity;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class SkuEntity {
    private Long id;
    private Long productId;
    private String skuCode;
    private String specName;
    private Long weightGram;
    private Long priceFen;
    private Boolean enabled;
    private Long version;
}
