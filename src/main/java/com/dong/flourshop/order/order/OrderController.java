package com.dong.flourshop.order.order;

import com.dong.flourshop.common.auth.AuthIdentity;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
public class OrderController {
    private final OrderService orders;
    private final OrderPaymentLifecycle payments;
    private final FulfillmentService fulfillment;

    public OrderController(OrderService orders, OrderPaymentLifecycle payments, FulfillmentService fulfillment) {
        this.orders = orders;
        this.payments = payments;
        this.fulfillment = fulfillment;
    }

    @PostMapping(path = "/api/v1/orders", consumes = "application/json")
    public ResponseEntity<Result<OrderView>> create(
            HttpServletRequest request,
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody CreateOrderRequest body) {
        requireIdempotencyKey(key);
        OrderView view = orders.create(AuthIdentity.requireUserId(request), key, body.quoteId());
        return ResponseEntity.created(URI.create("/api/v1/orders/" + view.orderNo()))
                .cacheControl(CacheControl.noStore())
                .body(Result.success(view));
    }

    @GetMapping("/api/v1/orders")
    public ResponseEntity<Result<OrderService.Page>> list(
            HttpServletRequest request,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "cursor", required = false) String cursor,
            @RequestParam(name = "size", required = false) String size) {
        return okNoStore(orders.list(AuthIdentity.requireUserId(request), status, cursor, size));
    }

    @GetMapping("/api/v1/orders/{orderNo}")
    public ResponseEntity<Result<OrderView>> detail(HttpServletRequest request,
                                                    @PathVariable("orderNo") String orderNo) {
        return okNoStore(orders.detail(AuthIdentity.requireUserId(request), orderNo));
    }

    @PostMapping(path = "/api/v1/orders/{orderNo}/cancellations", consumes = "application/json")
    public ResponseEntity<Result<OrderPaymentLifecycle.Cancellation>> cancel(
            HttpServletRequest request,
            @PathVariable("orderNo") String orderNo,
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @RequestBody(required = false) CancelRequest body) {
        requireIdempotencyKey(key);
        var created = payments.cancel(AuthIdentity.requireUserId(request), orderNo, key,
                body == null ? null : body.reason());
        var response = created.created()
                ? ResponseEntity.created(URI.create("/api/v1/orders/" + orderNo
                        + "/cancellations/" + created.data().cancellationNo()))
                : ResponseEntity.ok();
        return response.cacheControl(CacheControl.noStore()).body(Result.success(created.data()));
    }

    @GetMapping("/api/v1/orders/{orderNo}/cancellations/{cancellationNo}")
    public ResponseEntity<Result<OrderPaymentLifecycle.Cancellation>> cancellation(
            HttpServletRequest request,
            @PathVariable("orderNo") String orderNo,
            @PathVariable("cancellationNo") String cancellationNo) {
        return okNoStore(payments.cancellation(AuthIdentity.requireUserId(request), orderNo, cancellationNo));
    }

    @PostMapping("/api/v1/orders/{orderNo}/receipt")
    public ResponseEntity<Result<FulfillmentService.Receipt>> receive(
            HttpServletRequest request,
            @PathVariable("orderNo") String orderNo) {
        return okNoStore(fulfillment.receive(orderNo, AuthIdentity.requireUserId(request)));
    }

    @GetMapping("/api/v1/admin/orders")
    public ResponseEntity<Result<OrderService.Page>> adminList(
            HttpServletRequest request,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "orderNo", required = false) String orderNo,
            @RequestParam(name = "cursor", required = false) String cursor,
            @RequestParam(name = "size", required = false) String size) {
        return okNoStore(orders.adminList(AuthIdentity.requireUserId(request), status, orderNo, cursor, size));
    }

    @GetMapping("/api/v1/admin/orders/{orderNo}")
    public ResponseEntity<Result<FulfillmentService.AdminDetail>> adminDetail(
            @PathVariable("orderNo") String orderNo) {
        return okNoStore(fulfillment.detail(orderNo));
    }

    @PostMapping(path = "/api/v1/admin/orders/{orderNo}/shipment", consumes = "application/json")
    public ResponseEntity<Result<OrderView>> ship(
            HttpServletRequest request,
            @PathVariable("orderNo") String orderNo,
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody ShipRequest body) {
        requireIdempotencyKey(key);
        var result = fulfillment.ship(orderNo, AuthIdentity.requireUserId(request), key,
                body.carrierCode(), body.trackingNo());
        var response = result.created()
                ? ResponseEntity.created(URI.create("/api/v1/admin/orders/" + orderNo))
                : ResponseEntity.ok();
        return response.cacheControl(CacheControl.noStore()).body(Result.success(result.order()));
    }

    @Scheduled(fixedDelay = 5000)
    void expireOrders() {
        payments.expire();
        payments.resendClose();
    }

    private static void requireIdempotencyKey(String key) {
        if (key == null || !key.matches("[A-Za-z0-9._:-]{16,128}")) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "需要一个有效的 Idempotency-Key 请求头");
        }
    }

    private static <T> ResponseEntity<Result<T>> okNoStore(T data) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.success(data));
    }

    public record CreateOrderRequest(@NotBlank String quoteId) { }

    public record CancelRequest(String reason) { }

    public record ShipRequest(@NotBlank String carrierCode, @NotBlank String trackingNo) { }
}
