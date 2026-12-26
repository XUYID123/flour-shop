package com.dong.flourshop.user.controller;

import com.dong.flourshop.common.auth.AuthIdentity;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.result.Result;
import com.dong.flourshop.user.dto.AddressInput;
import com.dong.flourshop.user.service.AddressService;
import com.dong.flourshop.user.vo.AddressVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

/**
 * 本人收货地址簿接口：所有操作均从已验签 AuthIdentity 提取 userId（防 IDOR）。
 */
@RestController
@RequestMapping("/api/v1/addresses")
public class AddressController {
    private final AddressService addresses;

    public AddressController(AddressService addresses) {
        this.addresses = addresses;
    }

    @PostMapping
    public ResponseEntity<Result<AddressVO>> create(HttpServletRequest request,
                                                      @Valid @RequestBody AddressInput input) {
        AddressVO address = addresses.create(AuthIdentity.requireUserId(request), input);
        return ResponseEntity.created(URI.create("/api/v1/addresses/" + address.addressId()))
                .cacheControl(CacheControl.noStore())
                .body(Result.success(address));
    }

    @GetMapping
    public ResponseEntity<Result<List<AddressVO>>> list(HttpServletRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.success(addresses.list(AuthIdentity.requireUserId(request))));
    }

    @PutMapping("/{addressId}")
    public ResponseEntity<Result<AddressVO>> replace(HttpServletRequest request,
                                                       @PathVariable("addressId") String addressId,
                                                       @Valid @RequestBody AddressInput input) {
        AddressVO address = addresses.replace(AuthIdentity.requireUserId(request), parsePositiveId(addressId), input);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.success(address));
    }

    @DeleteMapping("/{addressId}")
    public ResponseEntity<Result<Void>> delete(HttpServletRequest request,
                                               @PathVariable("addressId") String addressId) {
        addresses.delete(AuthIdentity.requireUserId(request), parsePositiveId(addressId));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.success(null));
    }

    static long parsePositiveId(String value) {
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
