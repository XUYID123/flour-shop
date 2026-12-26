package com.dong.flourshop.infrastructure.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MessagingCoreTests {

    @Test
    void messageEventValidatesFieldsAndClonesBody() {
        byte[] raw = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
        var event = new MessageEvent(UUID.randomUUID(), 1, "trace-1", raw);
        raw[0] = 'X';
        assertThat(new String(event.body(), StandardCharsets.UTF_8)).isEqualTo("{\"ok\":true}");

        assertThatThrownBy(() -> new MessageEvent(UUID.randomUUID(), 0, null, raw))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MessageEvent(UUID.randomUUID(), 1, "bad\ntrace", raw))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MessageEvent(UUID.randomUUID(), 1, null, new byte[0]))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rocketMqConnectionEnforcesTlsWithCredentials() {
        assertThat(RocketMqConnection.configure("127.0.0.1:8081", false, "", "")).isNotNull();
        assertThat(RocketMqConnection.configure("127.0.0.1:8081", true, "ak", "sk")).isNotNull();

        assertThatThrownBy(() -> RocketMqConnection.configure("127.0.0.1:8081", false, "ak", "sk"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RocketMqConnection.configure("127.0.0.1:8081", true, "ak", ""))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void tradeEventsRoundTripAndRejectMismatchedTag() {
        var events = new TradeEvents(new ObjectMapper());
        var payload = new TradeEvents.Release("ORD-1001", "TIMEOUT");
        MessageEvent encoded = events.encode(TradeEvents.RELEASE, "ORD-1001", "trace-9", payload);

        TradeEvents.Envelope envelope = events.decode(TradeEvents.RELEASE, encoded);
        assertThat(envelope.aggregateId()).isEqualTo("ORD-1001");
        assertThat(events.payload(envelope, TradeEvents.Release.class)).isEqualTo(payload);

        assertThatThrownBy(() -> events.decode(TradeEvents.RESERVE, encoded))
                .isInstanceOf(IllegalArgumentException.class);

        String h1 = TradeEvents.requestHash(TradeEvents.WAREHOUSE, List.of(
                new TradeEvents.Item("200", 2), new TradeEvents.Item("100", 1)));
        String h2 = TradeEvents.requestHash(TradeEvents.WAREHOUSE, List.of(
                new TradeEvents.Item("100", 1), new TradeEvents.Item("200", 2)));
        assertThat(h1).isEqualTo(h2);
    }

    @Test
    void outboxRetryBackoffIsBoundedAndDeterministic() {
        UUID id = UUID.fromString("11111111-2222-3333-4444-555555555555");
        assertThat(JdbcMessageOutbox.retryDelaySeconds(1, id)).isEqualTo(2);
        assertThat(JdbcMessageOutbox.retryDelaySeconds(2, id)).isEqualTo(4);
        assertThat(JdbcMessageOutbox.retryDelaySeconds(3, id)).isEqualTo(8);
        int delay4 = JdbcMessageOutbox.retryDelaySeconds(4, id);
        assertThat(delay4).isBetween(16, 19);
        assertThat(JdbcMessageOutbox.retryDelaySeconds(10, id)).isEqualTo(delay4);
    }
}
