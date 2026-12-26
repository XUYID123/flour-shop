package com.dong.flourshop.pay.payment;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.OffsetDateTime;

public final class PaymentViews {
    private PaymentViews() { }

    public record Session(String paymentNo, String orderNo, String provider, String status, long amountFen,
                          String currency, OffsetDateTime expiresAt, ClientParams clientParams) { }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ClientParams(String mockPaymentNo,
                               String timeStamp,
                               String nonceStr,
                               @JsonProperty("package") String packageValue,
                               String signType,
                               String paySign,
                               String bankNote) {
        public ClientParams(String mockPaymentNo) {
            this(mockPaymentNo, null, null, null, null, null, null);
        }

        public static ClientParams wechatJsapi(String timeStamp, String nonceStr, String packageValue,
                                               String signType, String paySign) {
            return new ClientParams(null, timeStamp, nonceStr, packageValue, signType, paySign, null);
        }

        public static ClientParams offline(String bankNote) {
            return new ClientParams(null, null, null, null, null, null, bankNote);
        }
    }

    public record Event(String eventId, String paymentNo, String type, OffsetDateTime createdAt) { }

    public record Control(String orderNo, String state, String paymentStatus, String paymentNo, long amountFen,
                          String currency, boolean closeRequested, String refundStatus) { }

    public record CallbackAck(String code) { }
}
