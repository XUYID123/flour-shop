package com.dong.flourshop.user.service;

import com.dong.flourshop.common.auth.CustomerTierProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * 查询用户客户等级（仅读写 user_account），供 product/order 域通过 CustomerTierProvider 解耦调用。
 */
@Service
public class UserTierService implements CustomerTierProvider {
    private final JdbcClient jdbc;

    public UserTierService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String resolveTier(long userId) {
        if (userId <= 0) {
            return CustomerTierProvider.RETAIL;
        }
        return jdbc.sql("SELECT customer_tier FROM user_account WHERE id = ?")
                .param(userId)
                .query(String.class)
                .optional()
                .map(CustomerTierProvider::normalize)
                .orElse(CustomerTierProvider.RETAIL);
    }
}
