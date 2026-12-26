package com.dong.flourshop.common.checkout;

import java.time.OffsetDateTime;

/**
 * pay 域读取的订单支付上下文快照（用于解耦 order 与 pay）。
 */
public record PaymentContext(String orderNo, String userId, long amountFen, String currency,
                             String orderStatus, OffsetDateTime expiresAt) { }
