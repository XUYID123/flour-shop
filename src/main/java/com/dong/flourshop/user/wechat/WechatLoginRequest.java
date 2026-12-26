package com.dong.flourshop.user.wechat;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 微信小程序登录请求体（仅接受 wx.login 返回的临时 code 与可选昵称）。
 */
public record WechatLoginRequest(
        @NotBlank(message = "微信登录凭证不能为空")
        @Pattern(regexp = "^[A-Za-z0-9._:-]{4,128}$", message = "微信登录凭证格式不正确")
        String code,
        @Size(max = 64, message = "昵称长度不能超过64个字符")
        String nickname) {
}
