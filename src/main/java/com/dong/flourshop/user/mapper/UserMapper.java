package com.dong.flourshop.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dong.flourshop.user.entity.UserEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface UserMapper extends BaseMapper<UserEntity> {
    UserEntity findByUsername(@Param("username") String username);

    UserEntity findById(@Param("id") Long id);

    @Override
    int insert(UserEntity user);
}
