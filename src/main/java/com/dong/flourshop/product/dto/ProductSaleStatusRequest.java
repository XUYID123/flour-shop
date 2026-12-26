package com.dong.flourshop.product.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record ProductSaleStatusRequest(
        @NotNull SaleStatus status,
        @NotNull @Min(1) @Max(9223372036854775806L) Long expectedVersion) {
    public enum SaleStatus { ON_SALE, OFF_SHELF }
}
