package com.dong.flourshop.common.checkout;

/**
 * 解耦端口：由 pay 域实现，供 order 域在取消/超时时发起同步关单快路径（无包循环依赖）。
 */
@FunctionalInterface
public interface PaymentClosePort {
    CloseResult closeByOrder(String orderNo, String userId, long amountFen, String currency);

    record CloseResult(String orderNo, String state, String paymentNo) { }
}
