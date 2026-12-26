package com.dong.flourshop.common.auth;

/**
 * 权限回源加载端口：由 user 领域实现，供 infrastructure.security 调用，避免包循环依赖。
 */
@FunctionalInterface
public interface UserPermissionLoader {
    UserPermissionSnapshot load(long userId);
}
