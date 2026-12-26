package com.dong.flourshop.product.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record SkuCreateRequest(
        @NotBlank @Pattern(regexp = "[1-9][0-9]{0,18}") String productId,
        @NotBlank @Size(max = 50) @Pattern(regexp = "[A-Za-z0-9_-]+") String skuCode,
        @NotBlank @Size(max = 100) String specName,
        @NotNull @Min(100) @Max(50000) Long weightGram,
        @NotNull @Min(1) @Max(10000000) Long priceFen,
        @NotNull Boolean enabled) {

    public SkuCreateRequest {
        productId = strip(productId);
        skuCode = strip(skuCode);
        specName = strip(specName);
    }

    private static String strip(String value) {
        return value == null ? null : value.strip();
    }
}
