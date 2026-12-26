package com.dong.flourshop.common.auth;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;

import java.util.Optional;
import java.util.Set;

/**
 * 经由单体 JWT 验签与 RBAC 鉴权后写入 Servlet 请求属性的可信身份对象。
 * 业务层必须从此对象获取 userId，严禁信任客户端透传的 userId 参数（防 IDOR）。
 */
public record AuthIdentity(long userId, String username, Set<String> permissions) {
    public static final String REQUEST_ATTRIBUTE = AuthIdentity.class.getName();

    public AuthIdentity {
        if (userId <= 0) {
            throw new IllegalArgumentException("userId must be positive");
        }
        permissions = permissions == null ? Set.of() : Set.copyOf(permissions);
    }

    public String userIdText() {
        return Long.toString(userId);
    }

    public boolean hasPermission(String permission) {
        return permissions.contains(permission);
    }

    public static Optional<AuthIdentity> current(HttpServletRequest request) {
        if (request == null) {
            return Optional.empty();
        }
        Object attr = request.getAttribute(REQUEST_ATTRIBUTE);
        return attr instanceof AuthIdentity identity ? Optional.of(identity) : Optional.empty();
    }

    public static AuthIdentity require(HttpServletRequest request) {
        return current(request).orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    public static long requireUserId(HttpServletRequest request) {
        return require(request).userId();
    }
}
