package com.dong.flourshop.user.service;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.BizLog;
import com.dong.flourshop.user.dto.UserRegisterRequest;
import com.dong.flourshop.user.entity.UserEntity;
import com.dong.flourshop.user.mapper.RoleMapper;
import com.dong.flourshop.user.mapper.UserMapper;
import com.dong.flourshop.user.vo.UserVO;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Objects;

/**
 * 用户注册用例：事务外执行 BCrypt 哈希，事务内以 FOR SHARE 锁默认角色、唯一约束防重名并同事务登记缓存失效。
 */
@Service
public class UserService {
    private static final String DEFAULT_ROLE = "USER";

    private final UserMapper userMapper;
    private final RoleMapper roleMapper;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transactionTemplate;
    private final PermissionCacheInvalidator permissionInvalidator;

    public UserService(UserMapper userMapper, RoleMapper roleMapper, PasswordEncoder passwordEncoder,
                       PlatformTransactionManager transactionManager,
                       PermissionCacheInvalidator permissionInvalidator) {
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
        this.passwordEncoder = passwordEncoder;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.permissionInvalidator = permissionInvalidator;
    }

    @BizLog(action = "USER_REGISTER", bizId = "#result.userId")
    public UserVO register(UserRegisterRequest request) {
        if (userMapper.findByUsername(request.getUsername()) != null) {
            throw new BusinessException(ErrorCode.USERNAME_EXISTS);
        }
        String passwordHash = passwordEncoder.encode(request.getPassword());
        return Objects.requireNonNull(transactionTemplate.execute(status -> {
            Long roleId = roleMapper.findEnabledRoleIdForShare(DEFAULT_ROLE);
            if (roleId == null) {
                throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
            }
            UserEntity user = new UserEntity();
            user.setUsername(request.getUsername());
            user.setPasswordHash(passwordHash);
            user.setStatus("ENABLED");
            user.setTokenVersion(0L);
            try {
                if (userMapper.insert(user) != 1 || user.getId() == null) {
                    throw new IllegalStateException("User insert did not return a generated ID");
                }
            } catch (DuplicateKeyException exception) {
                throw new BusinessException(ErrorCode.USERNAME_EXISTS);
            }
            if (roleMapper.insertUserRole(user.getId(), roleId) != 1) {
                throw new IllegalStateException("Default role assignment failed");
            }
            permissionInvalidator.enqueueUser(user.getId());
            return new UserVO(user.getId().toString(), user.getUsername(), List.of(DEFAULT_ROLE));
        }));
    }
}
