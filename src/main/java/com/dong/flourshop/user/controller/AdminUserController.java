package com.dong.flourshop.user.controller;

import com.dong.flourshop.common.auth.AuthIdentity;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.result.Result;
import com.dong.flourshop.user.service.AdminUserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 当前登录身份查询（/api/v1/auth/me）与商家后台客户等级管理接口。
 */
@RestController
public class AdminUserController {
    private final AdminUserService service;

    public AdminUserController(AdminUserService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/auth/me")
    public ResponseEntity<Result<AdminUserService.AuthMeView>> me(HttpServletRequest request) {
        AuthIdentity identity = AuthIdentity.require(request);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.success(service.currentUserProfile(
                        identity.userId(), identity.username(), identity.permissions())));
    }

    @GetMapping("/api/v1/admin/users")
    public ResponseEntity<Result<AdminUserService.UserPage>> list(
            @RequestParam(name = "keyword", required = false) String keyword,
            @RequestParam(name = "tier", required = false) String tier,
            @RequestParam(name = "page", required = false, defaultValue = "1") int page,
            @RequestParam(name = "size", required = false, defaultValue = "20") int size) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.success(service.listUsers(keyword, tier, page, size)));
    }

    @PutMapping("/api/v1/admin/users/{userId}/tier")
    public ResponseEntity<Result<AdminUserService.AdminUserItem>> updateTier(
            @PathVariable("userId") String userId,
            @Valid @RequestBody UpdateTierRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.success(service.updateTier(parsePositiveId(userId), request.customerTier())));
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

    public record UpdateTierRequest(@NotBlank String customerTier) { }
}
