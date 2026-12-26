package com.dong.flourshop.user.service;

import com.dong.flourshop.common.auth.UserPermissionLoader;
import com.dong.flourshop.common.auth.UserPermissionSnapshot;
import com.dong.flourshop.user.mapper.PermissionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

/**
 * 实现 common.auth.UserPermissionLoader 端口，供 infrastructure.security 在单体内直接回源查库。
 */
@Service
public class UserPermissionService implements UserPermissionLoader {
    private final PermissionMapper mapper;

    public UserPermissionService(PermissionMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public UserPermissionSnapshot load(long userId) {
        boolean enabled = "ENABLED".equals(mapper.findUserStatus(userId));
        return new UserPermissionSnapshot(
                Long.toString(userId),
                enabled,
                enabled ? mapper.findEffectivePermissions(userId) : Set.of());
    }
}
