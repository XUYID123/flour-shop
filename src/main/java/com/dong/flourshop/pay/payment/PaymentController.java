package com.dong.flourshop.pay.payment;

import com.dong.flourshop.common.auth.AuthIdentity;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression("!'${flour.pay.mock.secret:}'.isBlank()")
public class PaymentController {
    private final PaymentService payments;

    public PaymentController(PaymentService payments) {
        this.payments = payments;
    }

    @PostMapping(path = "/api/v1/payment-sessions", consumes = "application/json")
    public ResponseEntity<Result<PaymentViews.Session>> create(
            HttpServletRequest request,
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody CreateRequest body) {
        if (key == null || !key.matches("[A-Za-z0-9._:-]{16,128}")) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        var created = payments.create(AuthIdentity.requireUserId(request), body.orderNo(), body.provider(), key);
        var response = created.created()
                ? ResponseEntity.created(URI.create("/api/v1/payment-sessions/" + created.data().paymentNo()))
                : ResponseEntity.ok();
        return response.cacheControl(CacheControl.noStore()).body(Result.success(created.data()));
    }

    @GetMapping("/api/v1/payment-sessions/{paymentNo}")
    public ResponseEntity<Result<PaymentViews.Session>> detail(HttpServletRequest request,
                                                               @PathVariable("paymentNo") String paymentNo) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.success(payments.find(AuthIdentity.requireUserId(request), paymentNo)));
    }

    @PostMapping(path = "/callbacks/payments/MOCK", consumes = "application/json")
    public ResponseEntity<Result<PaymentViews.CallbackAck>> callback(
            @RequestBody byte[] rawBody,
            @RequestHeader(name = "X-Callback-Timestamp", required = false) String timestamp,
            @RequestHeader(name = "X-Callback-Nonce", required = false) String nonce,
            @RequestHeader(name = "X-Callback-Signature", required = false) String signature) {
        payments.callback(rawBody, timestamp, nonce, signature);
        return ResponseEntity.status(HttpStatus.OK)
                .body(Result.success(new PaymentViews.CallbackAck("OK")));
    }

    @PostMapping(path = "/callbacks/payments/WECHAT_JSAPI", consumes = "application/json")
    public ResponseEntity<Result<PaymentViews.CallbackAck>> wechatCallback(
            @RequestBody byte[] rawBody,
            @RequestHeader(name = "Wechatpay-Timestamp", required = false) String timestamp,
            @RequestHeader(name = "Wechatpay-Nonce", required = false) String nonce,
            @RequestHeader(name = "Wechatpay-Signature", required = false) String signature) {
        payments.wechatCallback(rawBody, timestamp, nonce, signature);
        return ResponseEntity.status(HttpStatus.OK)
                .body(Result.success(new PaymentViews.CallbackAck("OK")));
    }

    @PostMapping(path = "/api/v1/admin/orders/{orderNo}/offline-payment-confirm", consumes = "application/json")
    public ResponseEntity<Result<PaymentViews.Session>> confirmOffline(
            @PathVariable("orderNo") String orderNo,
            @Valid @RequestBody OfflineConfirmRequest body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.success(payments.confirmOfflinePayment(orderNo, body.referenceNo())));
    }

    public record CreateRequest(@NotBlank String orderNo, @NotBlank String provider) { }

    public record OfflineConfirmRequest(@NotBlank String referenceNo) { }
}
