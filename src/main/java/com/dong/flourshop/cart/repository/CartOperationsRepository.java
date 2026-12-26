package com.dong.flourshop.cart.repository;

import com.dong.flourshop.common.trace.TraceContext;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CartOperationsRepository {
    private final JdbcTemplate jdbc;

    public CartOperationsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Receipt receipt(long userId, String requestId) {
        return jdbc.query("""
                SELECT fingerprint, result_quantity FROM cart_request WHERE user_id = ? AND request_id = ?
                """, (row, index) -> new Receipt(row.getString(1), row.getInt(2)), userId, requestId)
                .stream().findFirst().orElse(null);
    }

    public void recordReceipt(long userId, String requestId, String fingerprint, int quantity) {
        jdbc.update("""
                INSERT INTO cart_request(user_id, request_id, fingerprint, result_quantity, expires_at)
                VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP(3) + INTERVAL 7 DAY)
                """, userId, requestId, fingerprint, quantity);
    }

    public void audit(Long actor, long userId, String action, Long sku, Integer before, Integer after, String reference) {
        jdbc.update("""
                INSERT INTO cart_audit(actor_id, user_id, operation, sku_id, before_quantity, after_quantity, reference, trace_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, actor, userId, action, sku, before, after, reference, MDC.get(TraceContext.MDC_KEY));
    }

    public void touchAfterWrite(long userId) {
        jdbc.update("""
                INSERT INTO cart_activity(user_id) VALUES (?)
                ON DUPLICATE KEY UPDATE last_active_at = CURRENT_TIMESTAMP(3)
                """, userId);
    }

    public boolean hasActivity(long userId) {
        return Boolean.TRUE.equals(jdbc.query("SELECT user_id FROM cart_activity WHERE user_id = ?",
                java.sql.ResultSet::next, userId));
    }

    public void touchAfterRead(long userId) {
        jdbc.update("""
                UPDATE cart_activity SET last_active_at = CURRENT_TIMESTAMP(3)
                WHERE user_id = ? AND last_active_at < CURRENT_TIMESTAMP(3) - INTERVAL 1 DAY
                """, userId);
    }

    public boolean isRetired(long userId) {
        return Boolean.TRUE.equals(jdbc.query("SELECT user_id FROM cart_retired_user WHERE user_id = ?",
                java.sql.ResultSet::next, userId));
    }

    public record Receipt(String fingerprint, int quantity) { }
}
