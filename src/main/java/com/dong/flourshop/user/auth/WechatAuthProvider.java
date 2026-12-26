package com.dong.flourshop.user.auth;

/**
 * 微信小程序登录扩展端口：待具备正式营业执照主体与备案域名后接入 wx.login code2Session。
 */
public interface WechatAuthProvider {
    WechatIdentity exchangeCode(String jsCode);

    record WechatIdentity(String openId, String unionId, String phoneNumber) { }
}
