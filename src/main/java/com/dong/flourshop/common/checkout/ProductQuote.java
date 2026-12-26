package com.dong.flourshop.common.checkout;

import java.util.List;

/**
 * 结算时由 product 域返回的权威商品报价行。
 */
public record ProductQuote(List<Line> lines) {
    public record Line(String skuId, String productId, String productName, String specName,
                       Long weightGram, Long unitPriceFen, Long productVersion, Long skuVersion) { }
}
