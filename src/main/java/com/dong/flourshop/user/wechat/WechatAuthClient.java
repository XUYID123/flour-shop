package com.dong.flourshop.user.wechat;

/**
 * 微信登录凭证换取客户端抽象；严禁在数据库写事务内调用实现类。
 */
public interface WechatAuthClient {
    WechatSession exchangeCode(String code);
}
