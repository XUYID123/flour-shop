package com.dong.flourshop.user.wechat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * dev/test 本地 Mock 微信登录客户端：基于 code 确定性生成 mock openid，禁止用于生产环境。
 */
public class MockWechatAuthClient implements WechatAuthClient {
    @Override
    public WechatSession exchangeCode(String code) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(code.getBytes(StandardCharsets.UTF_8));
            String suffix = HexFormat.of().formatHex(digest).substring(0, 16);
            return new WechatSession("mock-openid-" + suffix, null);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}
