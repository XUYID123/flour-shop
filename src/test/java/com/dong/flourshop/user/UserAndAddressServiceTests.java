package com.dong.flourshop.user;

import com.dong.flourshop.common.auth.UserPermissionSnapshot;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.user.config.AddressProperties;
import com.dong.flourshop.user.dto.AddressInput;
import com.dong.flourshop.user.dto.UserRegisterRequest;
import com.dong.flourshop.user.entity.AddressEntity;
import com.dong.flourshop.user.entity.UserEntity;
import com.dong.flourshop.user.mapper.AddressMapper;
import com.dong.flourshop.user.mapper.PermissionMapper;
import com.dong.flourshop.user.mapper.RoleMapper;
import com.dong.flourshop.user.mapper.UserMapper;
import com.dong.flourshop.user.service.AddressService;
import com.dong.flourshop.user.service.PermissionCacheInvalidator;
import com.dong.flourshop.user.service.UserPermissionService;
import com.dong.flourshop.user.service.UserService;
import com.dong.flourshop.user.vo.AddressVO;
import com.dong.flourshop.user.vo.UserVO;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserAndAddressServiceTests {

    private static PlatformTransactionManager stubTxManager() {
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        return tm;
    }

    @Test
    void registerAssignsDefaultRoleHashesPasswordAndEnqueuesInvalidation() {
        UserMapper users = mock(UserMapper.class);
        RoleMapper roles = mock(RoleMapper.class);
        PermissionCacheInvalidator invalidator = mock(PermissionCacheInvalidator.class);
        var encoder = new BCryptPasswordEncoder(4);
        var service = new UserService(users, roles, encoder, stubTxManager(), invalidator);

        var req = new UserRegisterRequest();
        req.setUsername("miller_01");
        req.setPassword("Passw0rd!");

        when(users.findByUsername("miller_01")).thenReturn(null);
        when(roles.findEnabledRoleIdForShare("USER")).thenReturn(2L);
        doAnswer(inv -> {
            UserEntity entity = inv.getArgument(0);
            assertThat(entity.getPasswordHash()).isNotEqualTo("Passw0rd!");
            assertThat(encoder.matches("Passw0rd!", entity.getPasswordHash())).isTrue();
            entity.setId(88L);
            return 1;
        }).when(users).insert(any(UserEntity.class));
        when(roles.insertUserRole(88L, 2L)).thenReturn(1);

        UserVO vo = service.register(req);
        assertThat(vo.userId()).isEqualTo("88");
        assertThat(vo.username()).isEqualTo("miller_01");
        assertThat(vo.roles()).containsExactly("USER");
        verify(invalidator).enqueueUser(88L);
    }

    @Test
    void registerMapsConcurrentDuplicateKeyToUsernameExists() {
        UserMapper users = mock(UserMapper.class);
        RoleMapper roles = mock(RoleMapper.class);
        PermissionCacheInvalidator invalidator = mock(PermissionCacheInvalidator.class);
        var service = new UserService(users, roles, new BCryptPasswordEncoder(4), stubTxManager(), invalidator);

        var req = new UserRegisterRequest();
        req.setUsername("dup_user");
        req.setPassword("Passw0rd!");

        when(users.findByUsername("dup_user")).thenReturn(null);
        when(roles.findEnabledRoleIdForShare("USER")).thenReturn(2L);
        when(users.insert(any(UserEntity.class))).thenThrow(new DuplicateKeyException("uk_user_account_username"));

        assertThatThrownBy(() -> service.register(req))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("USERNAME_EXISTS");
        verify(invalidator, never()).enqueueUser(any(Long.class));
    }

    @Test
    void permissionServiceReturnsEmptyForDisabledUser() {
        PermissionMapper mapper = mock(PermissionMapper.class);
        var service = new UserPermissionService(mapper);

        when(mapper.findUserStatus(1L)).thenReturn("ENABLED");
        when(mapper.findEffectivePermissions(1L)).thenReturn(Set.of("order:create", "cart:write:own"));
        UserPermissionSnapshot active = service.load(1L);
        assertThat(active.enabled()).isTrue();
        assertThat(active.permissions()).containsExactlyInAnyOrder("order:create", "cart:write:own");

        when(mapper.findUserStatus(2L)).thenReturn("DISABLED");
        UserPermissionSnapshot disabled = service.load(2L);
        assertThat(disabled.enabled()).isFalse();
        assertThat(disabled.permissions()).isEmpty();
        verify(mapper, never()).findEffectivePermissions(2L);
    }

    @Test
    void addressServiceEnforcesRegionLimitAndOwnerLocking() {
        AddressMapper mapper = mock(AddressMapper.class);
        var props = new AddressProperties(Map.of("310115", "上海市浦东新区"));
        var service = new AddressService(mapper, props, stubTxManager());

        var badRegion = new AddressInput("张三", "13800138000", "999999", "未知路1号", false);
        assertThatThrownBy(() -> service.create(10L, badRegion))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("ADDRESS_REGION_UNSUPPORTED");

        var valid = new AddressInput(" 张三 ", "13800138000", "310115", " 世纪大道1号 ", true);
        when(mapper.lockOwnerStatus(10L)).thenReturn("ENABLED");
        when(mapper.countByOwner(10L)).thenReturn(20);
        assertThatThrownBy(() -> service.create(10L, valid))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("ADDRESS_LIMIT_EXCEEDED");

        when(mapper.countByOwner(10L)).thenReturn(0);
        doAnswer(inv -> {
            AddressEntity e = inv.getArgument(0);
            e.setId(501L);
            return 1;
        }).when(mapper).insert(any(AddressEntity.class));

        AddressVO created = service.create(10L, valid);
        assertThat(created.addressId()).isEqualTo("501");
        assertThat(created.receiver()).isEqualTo("张三");
        assertThat(created.detail()).isEqualTo("世纪大道1号");
        assertThat(created.isDefault()).isTrue();
        verify(mapper).clearDefault(10L, null);

        // Disabled owner rejected
        when(mapper.lockOwnerStatus(99L)).thenReturn("DISABLED");
        assertThatThrownBy(() -> service.delete(99L, 501L))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("FORBIDDEN");
    }
}
