package com.dong.flourshop.user.wechat;

/**
 * 微信 code2Session 换取的最小身份结果。
 */
public record WechatSession(String openId, String unionId) {
}
