package com.dong.flourshop.common.auth;

import java.util.Set;

/**
 * 用户权限快照：由 user 领域从数据库查询计算，供 infrastructure.security 鉴权与缓存使用。
 */
public record UserPermissionSnapshot(String userId, boolean enabled, Set<String> permissions) {
    public UserPermissionSnapshot {
        permissions = permissions == null ? Set.of() : Set.copyOf(permissions);
    }
}
