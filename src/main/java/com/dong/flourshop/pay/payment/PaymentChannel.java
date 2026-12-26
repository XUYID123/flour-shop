package com.dong.flourshop.pay.payment;

/**
 * 支付渠道适配器端口：现阶段实现 Mock 渠道，预留未来接入微信支付 V3。
 */
public interface PaymentChannel {
    String providerCode();

    boolean isSyncClose();
}
