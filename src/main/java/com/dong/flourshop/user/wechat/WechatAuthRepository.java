package com.dong.flourshop.user.wechat;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.util.Objects;

/**
 * 微信身份查询与建号仓储（仅访问 user 域自有表 user_account）。
 */
@Repository
class WechatAuthRepository {
    private final JdbcClient jdbc;

    WechatAuthRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Account findByOpenId(String openId) {
        return jdbc.sql("""
                SELECT id, username, nickname, status, wechat_unionid
                FROM user_account
                WHERE wechat_openid = ?
                """)
                .param(openId)
                .query((rs, row) -> new Account(
                        rs.getLong("id"),
                        rs.getString("username"),
                        rs.getString("nickname"),
                        rs.getString("status"),
                        rs.getString("wechat_unionid")))
                .optional()
                .orElse(null);
    }

    long insertWechatAccount(String username, String passwordHash, String nickname,
                             String openId, String unionId) {
        KeyHolder keys = new GeneratedKeyHolder();
        int updated = jdbc.sql("""
                INSERT INTO user_account (username, password_hash, nickname, status, token_version, wechat_openid, wechat_unionid)
                VALUES (:username, :passwordHash, :nickname, 'ENABLED', 0, :openId, :unionId)
                """)
                .param("username", username)
                .param("passwordHash", passwordHash)
                .param("nickname", nickname)
                .param("openId", openId)
                .param("unionId", unionId)
                .update(keys, "id");
        if (updated != 1 || keys.getKey() == null) {
            throw new IllegalStateException("WeChat user insert did not return a generated ID");
        }
        return Objects.requireNonNull(keys.getKey()).longValue();
    }

    void backfillUnionId(long userId, String unionId) {
        if (unionId == null || unionId.isBlank()) {
            return;
        }
        jdbc.sql("""
                UPDATE user_account
                SET wechat_unionid = ?
                WHERE id = ? AND wechat_unionid IS NULL
                """).params(unionId, userId).update();
    }

    record Account(long id, String username, String nickname, String status, String unionId) { }
}
