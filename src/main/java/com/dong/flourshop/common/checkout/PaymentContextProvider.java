package com.dong.flourshop.common.checkout;

/**
 * 解耦端口：由 order 域实现，供 pay 域在发起支付时读取订单金额、币种与待支付状态（无包循环依赖）。
 */
@FunctionalInterface
public interface PaymentContextProvider {
    PaymentContext load(long userId, String orderNo);

    /**
     * 当买家选择对公转账或月结挂账时，将待支付订单推进为 AWAITING_OFFLINE_CONFIRM。
     */
    default void markOfflinePending(String orderNo, String paymentMethod) {
        // Default no-op for unit test stubs that do not exercise offline settlement.
    }
}
