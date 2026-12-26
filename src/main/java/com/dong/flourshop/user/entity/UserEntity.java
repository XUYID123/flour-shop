package com.dong.flourshop.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * user_account 内部实体映射，严禁直接作为 HTTP 响应返回。
 */
@Getter
@Setter
@TableName("user_account")
public class UserEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String username;
    @JsonIgnore
    private String passwordHash;
    private String nickname;
    private String status;
    private Long tokenVersion;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
