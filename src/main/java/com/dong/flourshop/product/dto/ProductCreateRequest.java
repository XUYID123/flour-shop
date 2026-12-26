package com.dong.flourshop.product.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.net.URI;

public record ProductCreateRequest(
        @NotBlank @Pattern(regexp = "[1-9][0-9]{0,18}") String categoryId,
        @NotBlank @Size(max = 100) String name,
        @NotBlank @Size(max = 50) String brand,
        @NotNull GlutenType glutenType,
        @NotBlank @Size(max = 200) String usageText,
        @NotBlank @Size(max = 500) String ingredients,
        @NotBlank @Size(max = 500) String storage,
        @NotNull @Min(1) @Max(1095) Integer shelfLifeDays,
        @NotBlank @Size(max = 2048) String imageUrl) {

    public ProductCreateRequest {
        categoryId = trim(categoryId);
        name = trim(name);
        brand = trim(brand);
        usageText = trim(usageText);
        ingredients = trim(ingredients);
        storage = trim(storage);
        imageUrl = trim(imageUrl);
    }

    public enum GlutenType { HIGH, MEDIUM, LOW }

    @JsonIgnore
    @AssertTrue(message = "图片地址必须是有效的 HTTPS 地址，且不能携带账号或片段")
    public boolean isImageUrlValid() {
        if (imageUrl == null || imageUrl.isBlank()) {
            return true;
        }
        try {
            URI uri = URI.create(imageUrl);
            return "https".equalsIgnoreCase(uri.getScheme())
                    && uri.getHost() != null
                    && uri.getRawUserInfo() == null
                    && uri.getRawFragment() == null;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static String trim(String value) {
        return value == null ? null : value.strip();
    }
}
