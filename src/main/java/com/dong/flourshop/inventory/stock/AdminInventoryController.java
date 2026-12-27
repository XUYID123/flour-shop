package com.dong.flourshop.inventory.stock;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.result.Result;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 商家后台库存汇总与 FEFO 批次临期预警查询接口。
 */
@RestController
public class AdminInventoryController {
    private final InventoryAdminService service;

    public AdminInventoryController(InventoryAdminService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/admin/inventory/skus")
    public ResponseEntity<Result<List<InventoryAdminService.SkuStockSummary>>> skus(
            @RequestParam(name = "skuId", required = false) String skuId) {
        Long id = (skuId == null || skuId.isBlank()) ? null : parsePositiveId(skuId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.success(service.listSkuStocks(id)));
    }

    @GetMapping("/api/v1/admin/inventory/batches")
    public ResponseEntity<Result<List<InventoryAdminService.BatchView>>> batches(
            @RequestParam(name = "skuId", required = false) String skuId,
            @RequestParam(name = "qualityStatus", required = false) String qualityStatus,
            @RequestParam(name = "expiringWithinDays", required = false) Integer expiringWithinDays,
            @RequestParam(name = "expiredOnly", required = false, defaultValue = "false") boolean expiredOnly) {
        Long id = (skuId == null || skuId.isBlank()) ? null : parsePositiveId(skuId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.success(service.listBatches(id, qualityStatus, expiringWithinDays, expiredOnly)));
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
}
