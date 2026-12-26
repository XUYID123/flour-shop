package com.dong.flourshop.common.auth;

/**
 * RBAC 权限缓存的 Redis Key 契约，花括号 Hash Tag 保证同一用户的多键 Lua 处于同一 slot。
 */
public final class PermissionCacheKeys {
    private PermissionCacheKeys() { }

    public static String user(String prefix, String userId) {
        return prefix + ":user:{" + userId + "}";
    }

    public static String epoch(String prefix, String userId) {
        return user(prefix, userId) + ":epoch";
    }

    public static String lock(String prefix, String userId) {
        return user(prefix, userId) + ":lock";
    }
}
