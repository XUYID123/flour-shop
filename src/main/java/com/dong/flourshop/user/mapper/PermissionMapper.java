package com.dong.flourshop.user.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Set;

@Mapper
public interface PermissionMapper {
    String findUserStatus(@Param("userId") long userId);

    Set<String> findEffectivePermissions(@Param("userId") long userId);
}
