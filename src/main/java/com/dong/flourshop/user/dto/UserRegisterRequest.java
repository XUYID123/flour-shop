package com.dong.flourshop.user.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.Setter;

/**
 * 公开注册 DTO：仅接受用户名与密码，禁止传入角色/权限/状态。
 */
@Getter
@Setter
public class UserRegisterRequest {
    @NotBlank(message = "用户名不能为空")
    @Pattern(regexp = "^[A-Za-z0-9_]{3,32}$", message = "用户名须为3至32位字母、数字或下划线")
    private String username;

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @NotBlank(message = "密码不能为空")
    @Pattern(regexp = "^[\\x21-\\x7e]{8,72}$", message = "密码须为8至72位ASCII非空白可打印字符")
    private String password;
}
