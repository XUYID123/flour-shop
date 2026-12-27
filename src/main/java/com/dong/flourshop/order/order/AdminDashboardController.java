package com.dong.flourshop.order.order;

import com.dong.flourshop.common.result.Result;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 商家 PC 后台经营概览聚合接口。
 */
@RestController
public class AdminDashboardController {
    private final AdminDashboardService dashboard;

    public AdminDashboardController(AdminDashboardService dashboard) {
        this.dashboard = dashboard;
    }

    @GetMapping("/api/v1/admin/dashboard/summary")
    public ResponseEntity<Result<AdminDashboardService.Summary>> summary() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.success(dashboard.summary()));
    }
}
