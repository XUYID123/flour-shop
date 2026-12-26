package com.dong.flourshop.pay.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 微信支付 V3（JSAPI 小程序支付）与线下对公/月结提示配置；所有密钥仅从环境变量注入。
 */
@ConfigurationProperties(prefix = "flour.pay.wechat")
public record WechatPayProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("") String appId,
        @DefaultValue("") String mchId,
        @DefaultValue("") String mchSerialNo,
        @DefaultValue("") String apiV3Key,
        @DefaultValue("") String merchantPrivateKeyLocation,
        @DefaultValue("") String platformPublicKeyLocation,
        @DefaultValue("") String notifyUrl,
        @DefaultValue("请联系销售获取对公银行账户，转账备注订单号") String corporateBankNote,
        @DefaultValue("已登记月结挂账，财务核销后自动安排发货") String monthlyCreditNote) {
}
