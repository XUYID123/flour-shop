package com.dong.flourshop.infrastructure.messaging;

import org.apache.rocketmq.client.apis.ClientException;
import org.apache.rocketmq.client.apis.producer.Producer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 单库多 Topic 事务性 Outbox：业务写在同一本地事务内调用 enqueue，后台 Worker 在无锁状态下投递 RocketMQ。
 * 表结构对应 V1__init_messaging_tables.sql 中的 rocketmq_outbox。
 */
public final class JdbcMessageOutbox {
    private static final Logger log = LoggerFactory.getLogger(JdbcMessageOutbox.class);

    private final JdbcClient jdbc;
    private final TransactionTemplate claimTransactions;

    public JdbcMessageOutbox(DataSource dataSource) {
        this(dataSource, new JdbcTransactionManager(dataSource));
    }

    public JdbcMessageOutbox(DataSource dataSource, PlatformTransactionManager transactionManager) {
        this.jdbc = JdbcClient.create(dataSource);
        this.claimTransactions = new TransactionTemplate(transactionManager);
        this.claimTransactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.claimTransactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /**
     * 在调用方已开启的业务事务内登记待投递消息；必须保证与业务状态变更同提交/同回滚。
     */
    public void enqueue(String topic, String tag, String aggregateId, MessageEvent event) {
        RocketMqTransport.requireName(topic, "topic");
        RocketMqTransport.requireName(tag, "tag");
        Objects.requireNonNull(event, "event");
        if (aggregateId == null || aggregateId.isBlank() || aggregateId.length() > 64) {
            throw new IllegalArgumentException("Invalid aggregateId");
        }
        String payload = new String(event.body(), StandardCharsets.UTF_8);
        jdbc.sql("""
                INSERT INTO rocketmq_outbox (event_id, topic, tag, aggregate_id, trace_id, payload, status)
                VALUES (?, ?, ?, ?, ?, ?, 'PENDING')
                """)
                .params(event.eventId().toString(), topic, tag, aggregateId, event.traceId(), payload)
                .update();
    }

    public void relayTopic(String topic, RocketMqTransport transport, Supplier<Producer> producer) {
        relayTopic(topic, (tag, event) -> transport.send(producer.get(), tag, event));
    }

    public void relayTopic(String topic, Sender sender) {
        RocketMqTransport.requireName(topic, "topic");
        Objects.requireNonNull(sender, "sender");
        relayInternal(topic, (rowTopic, tag, event) -> sender.send(tag, event));
    }

    public void relay(TopicSender sender) {
        Objects.requireNonNull(sender, "sender");
        relayInternal(null, sender);
    }

    private void relayInternal(String topicFilter, TopicSender sender) {
        for (int sent = 0; sent < 8 && !Thread.currentThread().isInterrupted(); sent++) {
            Due row = claimTransactions.execute(status -> claim(topicFilter));
            if (row == null) {
                return;
            }
            String eventId = row.event().eventId().toString();
            try {
                sender.send(row.topic(), row.tag(), row.event());
            } catch (ClientException | RuntimeException failure) {
                String kind = failure.getClass().getSimpleName();
                int delaySeconds = retryDelaySeconds(row.attempts(), row.event().eventId());
                jdbc.sql("""
                        UPDATE rocketmq_outbox
                        SET status = 'PENDING',
                            available_at = TIMESTAMPADD(SECOND, ?, CURRENT_TIMESTAMP(3)),
                            leased_until = NULL,
                            last_error = ?
                        WHERE id = ? AND sent_at IS NULL AND attempts = ?
                        """)
                        .params(delaySeconds, truncateError(kind), row.id(), row.attempts())
                        .update();
                log.warn("event=OUTBOX_RETRY topic={} eventId={} tag={} traceId={} attempt={} errorType={}",
                        row.topic(), eventId, row.tag(), row.event().traceId(), row.attempts(), kind);
                continue;
            }
            jdbc.sql("""
                    UPDATE rocketmq_outbox
                    SET status = 'SENT',
                        sent_at = CURRENT_TIMESTAMP(3),
                        leased_until = NULL,
                        last_error = NULL
                    WHERE id = ? AND sent_at IS NULL AND attempts = ?
                    """)
                    .params(row.id(), row.attempts())
                    .update();
        }
    }

    static int retryDelaySeconds(int attempts, UUID eventId) {
        int delay = 1 << Math.min(attempts, 4);
        return attempts < 4 ? delay : delay + Math.floorMod(eventId.hashCode(), 4);
    }

    private Due claim(String topicFilter) {
        Due row;
        if (topicFilter == null) {
            row = jdbc.sql("""
                    SELECT id, event_id, topic, tag, trace_id, payload, attempts
                    FROM rocketmq_outbox
                    WHERE status IN ('PENDING', 'PROCESSING')
                      AND sent_at IS NULL
                      AND available_at <= CURRENT_TIMESTAMP(3)
                    ORDER BY available_at, id
                    LIMIT 1 FOR UPDATE SKIP LOCKED
                    """)
                    .query((rs, index) -> mapDue(rs))
                    .optional()
                    .orElse(null);
        } else {
            row = jdbc.sql("""
                    SELECT id, event_id, topic, tag, trace_id, payload, attempts
                    FROM rocketmq_outbox
                    WHERE topic = ?
                      AND status IN ('PENDING', 'PROCESSING')
                      AND sent_at IS NULL
                      AND available_at <= CURRENT_TIMESTAMP(3)
                    ORDER BY available_at, id
                    LIMIT 1 FOR UPDATE SKIP LOCKED
                    """)
                    .param(topicFilter)
                    .query((rs, index) -> mapDue(rs))
                    .optional()
                    .orElse(null);
        }
        if (row != null) {
            jdbc.sql("""
                    UPDATE rocketmq_outbox
                    SET status = 'PROCESSING',
                        leased_until = TIMESTAMPADD(SECOND, 30, CURRENT_TIMESTAMP(3)),
                        available_at = TIMESTAMPADD(SECOND, 30, CURRENT_TIMESTAMP(3)),
                        attempts = LEAST(attempts + 1, 1000000)
                    WHERE id = ?
                    """)
                    .param(row.id())
                    .update();
        }
        return row;
    }

    private static Due mapDue(java.sql.ResultSet rs) throws java.sql.SQLException {
        long id = rs.getLong("id");
        UUID eventId = UUID.fromString(rs.getString("event_id"));
        String topic = rs.getString("topic");
        String tag = rs.getString("tag");
        String traceId = rs.getString("trace_id");
        byte[] body = rs.getString("payload").getBytes(StandardCharsets.UTF_8);
        int nextAttempts = Math.min(rs.getInt("attempts") + 1, 1_000_000);
        return new Due(id, topic, tag, new MessageEvent(eventId, 1, traceId, body), nextAttempts);
    }

    private static String truncateError(String error) {
        return error.length() <= 512 ? error : error.substring(0, 512);
    }

    private record Due(long id, String topic, String tag, MessageEvent event, int attempts) { }

    @FunctionalInterface
    public interface Sender {
        String send(String tag, MessageEvent event) throws ClientException;
    }

    @FunctionalInterface
    public interface TopicSender {
        String send(String topic, String tag, MessageEvent event) throws ClientException;
    }
}
