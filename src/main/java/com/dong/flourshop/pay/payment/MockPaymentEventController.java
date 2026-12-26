package com.dong.flourshop.pay.payment;

import com.dong.flourshop.common.result.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/**
 * Mock 支付触发接口：严格限定仅 dev/test Profile 装配，生产环境物理隔离。
 */
@RestController
@Profile({"dev", "test"})
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression("!'${flour.pay.mock.secret:}'.isBlank()")
public class MockPaymentEventController {
    private final PaymentService payments;

    public MockPaymentEventController(PaymentService payments) {
        this.payments = payments;
    }

    @PostMapping(path = "/api/v1/test/payment-sessions/{paymentNo}/events", consumes = "application/json")
    public ResponseEntity<Result<PaymentViews.Event>> create(@PathVariable("paymentNo") String paymentNo,
                                                             @Valid @RequestBody EventRequest body) {
        var created = payments.createMockEvent(paymentNo, body.type());
        var response = created.created()
                ? ResponseEntity.created(URI.create("/api/v1/test/payment-sessions/"
                        + paymentNo + "/events/" + created.data().eventId()))
                : ResponseEntity.ok();
        return response.cacheControl(CacheControl.noStore()).body(Result.success(created.data()));
    }

    @GetMapping("/api/v1/test/payment-sessions/{paymentNo}/events/{eventId}")
    public ResponseEntity<Result<PaymentViews.Event>> find(@PathVariable("paymentNo") String paymentNo,
                                                           @PathVariable("eventId") String eventId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.success(payments.mockEvent(paymentNo, eventId)));
    }

    @Scheduled(fixedDelay = 1000)
    void deliver() {
        payments.deliverMockCallbacks();
    }

    @Scheduled(fixedDelay = 500)
    void confirmCloses() {
        payments.confirmChannelCloses();
    }

    public record EventRequest(@NotBlank String type) { }
}
