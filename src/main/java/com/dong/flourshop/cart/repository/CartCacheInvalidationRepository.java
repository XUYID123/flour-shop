package com.dong.flourshop.cart.repository;

import com.dong.flourshop.common.trace.TraceContext;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class CartCacheInvalidationRepository {
    private final JdbcTemplate jdbc;

    public CartCacheInvalidationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void enqueue(long userId, String token) {
        jdbc.update("""
                INSERT INTO cart_cache_invalidation(user_id, token, trace_id) VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE token = ?, trace_id = ?, attempts = 0, next_attempt_at = CURRENT_TIMESTAMP(3)
                """, userId, token, MDC.get(TraceContext.MDC_KEY), token, MDC.get(TraceContext.MDC_KEY));
    }

    public List<Task> pending() {
        return jdbc.query("""
                SELECT user_id, token, attempts, trace_id FROM cart_cache_invalidation
                WHERE next_attempt_at <= CURRENT_TIMESTAMP(3)
                ORDER BY next_attempt_at, user_id LIMIT 100
                """, (row, index) -> new Task(row.getLong(1), row.getString(2), row.getInt(3), row.getString(4)));
    }

    public void acknowledge(Task task) {
        jdbc.update("DELETE FROM cart_cache_invalidation WHERE user_id = ? AND token = ?", task.userId(), task.token());
    }

    public void defer(Task task, int delaySeconds) {
        jdbc.update("""
                UPDATE cart_cache_invalidation
                SET next_attempt_at = TIMESTAMPADD(SECOND, ?, CURRENT_TIMESTAMP(3)), attempts = attempts + 1
                WHERE user_id = ? AND token = ? AND attempts = ?
                """, delaySeconds, task.userId(), task.token(), task.attempts());
    }

    public record Task(long userId, String token, int attempts, String traceId) { }
}
