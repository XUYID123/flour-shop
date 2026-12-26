package com.dong.flourshop.inventory.reservation;

import com.dong.flourshop.infrastructure.messaging.JdbcMessageOutbox;
import com.dong.flourshop.infrastructure.messaging.OutboxWorkers;
import com.dong.flourshop.infrastructure.messaging.RocketMqProperties;
import com.dong.flourshop.infrastructure.messaging.RocketMqTransport;
import com.dong.flourshop.infrastructure.messaging.TradeEvents;
import org.apache.rocketmq.client.apis.ClientConfiguration;
import org.apache.rocketmq.client.apis.ClientException;
import org.apache.rocketmq.client.apis.consumer.PushConsumer;
import org.apache.rocketmq.client.apis.producer.Producer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.Set;

/**
 * 按 flour.rocketmq.enabled 开关启用的库存命令消费者与结果 Outbox 投递器。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "flour.rocketmq", name = "enabled", havingValue = "true")
public class InventoryMessagingConfiguration {

    @Bean
    RocketMqTransport inventoryResultsTransport(ClientConfiguration connection) {
        return new RocketMqTransport(connection, TradeEvents.RESULT_TOPIC);
    }

    @Bean(destroyMethod = "close")
    @Lazy
    Producer inventoryResultsProducer(RocketMqTransport inventoryResultsTransport) throws ClientException {
        return inventoryResultsTransport.openProducer();
    }

    @Bean(destroyMethod = "close")
    @Lazy
    PushConsumer inventoryCommandsConsumer(ClientConfiguration connection,
                                           ReservationCommands commands) throws ClientException {
        return new RocketMqTransport(connection, TradeEvents.COMMAND_TOPIC)
                .subscribe(TradeEvents.INVENTORY_GROUP,
                        Set.of(TradeEvents.RESERVE, TradeEvents.RELEASE, TradeEvents.CONFIRM),
                        commands::receive);
    }

    @Bean
    OutboxWorkers inventoryResultsRelay(JdbcMessageOutbox outbox,
                                        RocketMqTransport inventoryResultsTransport,
                                        ObjectProvider<Producer> inventoryResultsProducer,
                                        RocketMqProperties properties) {
        return new OutboxWorkers(
                outbox,
                TradeEvents.RESULT_TOPIC,
                (tag, event) -> inventoryResultsTransport.send(inventoryResultsProducer.getObject(), tag, event),
                properties.outboxWorkers(),
                properties.outboxPollMs());
    }

    @Bean
    InventorySubscription inventorySubscription(ObjectProvider<PushConsumer> inventoryCommandsConsumer) {
        return new InventorySubscription(inventoryCommandsConsumer);
    }

    public record InventorySubscription(ObjectProvider<PushConsumer> consumer) {
        @Scheduled(fixedDelay = 5000)
        void subscribe() {
            consumer.getObject();
        }
    }
}
