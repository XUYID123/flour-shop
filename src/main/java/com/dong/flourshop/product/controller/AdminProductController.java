package com.dong.flourshop.product.controller;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.result.Result;
import com.dong.flourshop.product.service.AdminProductService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 商家后台全量商品查询与 SKU 批发等级价配置接口。
 */
@RestController
public class AdminProductController {
    private final AdminProductService service;

    public AdminProductController(AdminProductService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/admin/products")
    public ResponseEntity<Result<AdminProductService.AdminProductPage>> list(
            @RequestParam(name = "categoryId", required = false) String categoryId,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "keyword", required = false) String keyword,
            @RequestParam(name = "page", required = false, defaultValue = "1") int page,
            @RequestParam(name = "size", required = false, defaultValue = "20") int size) {
        Long catId = (categoryId == null || categoryId.isBlank()) ? null : parsePositiveId(categoryId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.success(service.list(catId, status, keyword, page, size)));
    }

    @GetMapping("/api/v1/admin/products/{productId}")
    public ResponseEntity<Result<AdminProductService.AdminProductDetail>> detail(
            @PathVariable("productId") String productId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.success(service.detail(parsePositiveId(productId))));
    }

    @PutMapping("/api/v1/admin/skus/{skuId}/tier-prices")
    public ResponseEntity<Result<Map<String, Long>>> updateTierPrices(
            @PathVariable("skuId") String skuId,
            @Valid @RequestBody TierPricesRequest body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.success(service.updateSkuTierPrices(parsePositiveId(skuId), body.prices())));
    }

    private static long parsePositiveId(String value) {
        if (value != null && value.matches("[1-9][0-9]{0,18}")) {
            try {
                return Long.parseLong(value);
            } catch (NumberFormatException invalid) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR);
            }
        }
        throw new BusinessException(ErrorCode.VALIDATION_ERROR);
    }

    public record TierPricesRequest(@NotEmpty Map<String, Long> prices) { }
}
