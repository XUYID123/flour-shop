package com.dong.flourshop.user.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface RoleMapper {
    Long findEnabledRoleIdForShare(@Param("roleCode") String roleCode);

    int insertUserRole(@Param("userId") Long userId, @Param("roleId") Long roleId);
}
