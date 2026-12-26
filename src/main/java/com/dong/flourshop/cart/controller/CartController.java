package com.dong.flourshop.cart.controller;

import com.dong.flourshop.cart.dto.CartAdjustmentInput;
import com.dong.flourshop.cart.dto.CartQuantityInput;
import com.dong.flourshop.cart.service.CartService;
import com.dong.flourshop.cart.vo.CartItem;
import com.dong.flourshop.common.auth.AuthIdentity;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.result.Result;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 本人购物车接口：全部从已验签 AuthIdentity 获取 userId（防 IDOR）。
 */
@RestController
@RequestMapping("/api/v1/cart/items")
public class CartController {
    private final CartService cart;

    public CartController(CartService cart) {
        this.cart = cart;
    }

    @GetMapping
    public ResponseEntity<Result<List<CartItem>>> list(HttpServletRequest request) {
        return response(cart.list(AuthIdentity.requireUserId(request)));
    }

    @PutMapping(path = "/{skuId}", consumes = "application/json")
    public ResponseEntity<Result<CartItem>> put(HttpServletRequest request,
                                                @PathVariable("skuId") String skuId,
                                                @RequestHeader(name = "Idempotency-Key", required = false) String key,
                                                @Valid @RequestBody CartQuantityInput input) {
        return response(cart.put(AuthIdentity.requireUserId(request), parseSkuId(skuId), input.quantity(), key));
    }

    @PostMapping(path = "/{skuId}/adjustments", consumes = "application/json")
    public ResponseEntity<Result<CartService.Adjustment>> adjust(HttpServletRequest request,
                                                                 @PathVariable("skuId") String skuId,
                                                                 @Valid @RequestBody CartAdjustmentInput input) {
        return response(cart.adjust(AuthIdentity.requireUserId(request), parseSkuId(skuId), input.delta(), input.requestId()));
    }

    @DeleteMapping("/{skuId}")
    public ResponseEntity<Result<Void>> delete(HttpServletRequest request,
                                               @PathVariable("skuId") String skuId,
                                               @RequestHeader(name = "Idempotency-Key", required = false) String key) {
        cart.delete(AuthIdentity.requireUserId(request), parseSkuId(skuId), key);
        return response(null);
    }

    static long parseSkuId(String value) {
        if (value != null && value.matches("[1-9][0-9]{0,18}")) {
            try {
                return Long.parseLong(value);
            } catch (NumberFormatException invalid) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR);
            }
        }
        throw new BusinessException(ErrorCode.VALIDATION_ERROR);
    }

    private static <T> ResponseEntity<Result<T>> response(T data) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.success(data));
    }
}
