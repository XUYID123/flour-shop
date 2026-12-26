package com.dong.flourshop.infrastructure.messaging;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.Objects;
import java.util.UUID;

/**
 * 消费端同事务 Inbox 去重（rocketmq_inbox(consumer_group, event_id)）。
 * 严禁在 sideEffect 回调内执行外部 HTTP/RPC 或长耗时阻塞调用，仅做本地短事务落库。
 */
public final class JdbcMessageInbox {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public JdbcMessageInbox(DataSource dataSource) {
        this(dataSource, new JdbcTransactionManager(dataSource));
    }

    public JdbcMessageInbox(DataSource dataSource, PlatformTransactionManager transactionManager) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /**
     * 在短事务内尝试登记 (group, eventId)；已消费过直接返回 false，未消费过执行 sideEffect 并提交。
     */
    public boolean consumeOnce(String group, UUID eventId, Runnable sideEffect) {
        RocketMqTransport.requireName(group, "group");
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(sideEffect, "sideEffect");
        return Boolean.TRUE.equals(transactions.execute(status -> {
            try {
                jdbc.update("INSERT INTO rocketmq_inbox (consumer_group, event_id) VALUES (?, ?)",
                        group, eventId.toString());
            } catch (DuplicateKeyException duplicate) {
                return false;
            }
            sideEffect.run();
            return true;
        }));
    }

    /**
     * 只读检查某事件是否已记录在 Inbox 中，供消费者在进入短事务前做外部前置准备或快速跳过。
     */
    public boolean isConsumed(String group, UUID eventId) {
        RocketMqTransport.requireName(group, "group");
        Objects.requireNonNull(eventId, "eventId");
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(1) FROM rocketmq_inbox WHERE consumer_group = ? AND event_id = ?",
                Integer.class, group, eventId.toString());
        return count != null && count > 0;
    }
}
