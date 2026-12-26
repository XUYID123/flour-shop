package com.dong.flourshop.product.entity;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CategoryEntity {
    private Long id;
    private String name;
    private Integer sort;
    private Boolean enabled;
}
