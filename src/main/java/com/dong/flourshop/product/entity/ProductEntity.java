package com.dong.flourshop.product.entity;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ProductEntity {
    private Long id;
    private Long categoryId;
    private String name;
    private String brand;
    private String glutenType;
    private String usageText;
    private String ingredients;
    private String storage;
    private Integer shelfLifeDays;
    private String imageUrl;
    private String status;
    private Long version;
}
