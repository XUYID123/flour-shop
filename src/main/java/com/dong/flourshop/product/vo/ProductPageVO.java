package com.dong.flourshop.product.vo;

import java.util.List;

public record ProductPageVO(List<ProductSummaryVO> items, long page, int size, long total) { }
