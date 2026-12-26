package com.dong.flourshop.order.messaging;

import com.dong.flourshop.infrastructure.messaging.JdbcMessageOutbox;
import com.dong.flourshop.infrastructure.messaging.OutboxWorkers;
import com.dong.flourshop.infrastructure.messaging.RocketMqProperties;
import com.dong.flourshop.infrastructure.messaging.RocketMqTransport;
import com.dong.flourshop.infrastructure.messaging.TradeEvents;
import com.dong.flourshop.order.order.OrderPaymentLifecycle;
import com.dong.flourshop.order.order.OrderReservationResults;
import com.dong.flourshop.order.seckill.SeckillService;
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
 * 按 flour.rocketmq.enabled 开关启用的订单与秒杀消息通道及消费者。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "flour.rocketmq", name = "enabled", havingValue = "true")
public class OrderMessagingConfiguration {

    @Bean
    RocketMqTransport inventoryCommandTransport(ClientConfiguration connection) {
        return new RocketMqTransport(connection, TradeEvents.COMMAND_TOPIC);
    }

    @Bean(destroyMethod = "close")
    @Lazy
    Producer inventoryCommandProducer(RocketMqTransport inventoryCommandTransport) throws ClientException {
        return inventoryCommandTransport.openProducer();
    }

    @Bean
    OutboxWorkers inventoryCommandRelay(JdbcMessageOutbox outbox,
                                        RocketMqTransport inventoryCommandTransport,
                                        ObjectProvider<Producer> inventoryCommandProducer,
                                        RocketMqProperties properties) {
        return new OutboxWorkers(
                outbox,
                TradeEvents.COMMAND_TOPIC,
                (tag, event) -> inventoryCommandTransport.send(inventoryCommandProducer.getObject(), tag, event),
                properties.outboxWorkers(),
                properties.outboxPollMs());
    }

    @Bean
    RocketMqTransport paymentCommandTransport(ClientConfiguration connection) {
        return new RocketMqTransport(connection, TradeEvents.PAYMENT_COMMAND_TOPIC);
    }

    @Bean(destroyMethod = "close")
    @Lazy
    Producer paymentCommandProducer(RocketMqTransport paymentCommandTransport) throws ClientException {
        return paymentCommandTransport.openProducer();
    }

    @Bean
    OutboxWorkers paymentCommandRelay(JdbcMessageOutbox outbox,
                                      RocketMqTransport paymentCommandTransport,
                                      ObjectProvider<Producer> paymentCommandProducer,
                                      RocketMqProperties properties) {
        return new OutboxWorkers(
                outbox,
                TradeEvents.PAYMENT_COMMAND_TOPIC,
                (tag, event) -> paymentCommandTransport.send(paymentCommandProducer.getObject(), tag, event),
                properties.outboxWorkers(),
                properties.outboxPollMs());
    }

    @Bean
    RocketMqTransport seckillOrderTransport(ClientConfiguration connection) {
        return new RocketMqTransport(connection, TradeEvents.SECKILL_ORDER_TOPIC);
    }

    @Bean(destroyMethod = "close")
    @Lazy
    Producer seckillOrderProducer(RocketMqTransport seckillOrderTransport) throws ClientException {
        return seckillOrderTransport.openProducer();
    }

    @Bean
    OutboxWorkers seckillOrderRelay(JdbcMessageOutbox outbox,
                                    RocketMqTransport seckillOrderTransport,
                                    ObjectProvider<Producer> seckillOrderProducer,
                                    RocketMqProperties properties) {
        return new OutboxWorkers(
                outbox,
                TradeEvents.SECKILL_ORDER_TOPIC,
                (tag, event) -> seckillOrderTransport.send(seckillOrderProducer.getObject(), tag, event),
                properties.outboxWorkers(),
                properties.outboxPollMs());
    }

    @Bean(destroyMethod = "close")
    @Lazy
    PushConsumer orderInventoryResultsConsumer(ClientConfiguration connection,
                                               OrderReservationResults results) throws ClientException {
        return new RocketMqTransport(connection, TradeEvents.RESULT_TOPIC)
                .subscribe(TradeEvents.ORDER_GROUP,
                        Set.of(TradeEvents.RESERVED, TradeEvents.REJECTED, TradeEvents.RELEASED,
                                TradeEvents.CONFIRMED, TradeEvents.INVENTORY_OPERATION_REJECTED),
                        results::receive);
    }

    @Bean(destroyMethod = "close")
    @Lazy
    PushConsumer orderPaymentResultsConsumer(ClientConfiguration connection,
                                             OrderPaymentLifecycle lifecycle) throws ClientException {
        return new RocketMqTransport(connection, TradeEvents.PAYMENT_RESULT_TOPIC)
                .subscribe(TradeEvents.ORDER_PAYMENT_GROUP,
                        Set.of(TradeEvents.PAYMENT_CLOSED, TradeEvents.PAYMENT_SUCCEEDED,
                                TradeEvents.PAYMENT_REFUNDED, TradeEvents.PAYMENT_REFUND_FAILED),
                        lifecycle::receive);
    }

    @Bean(destroyMethod = "close")
    @Lazy
    PushConsumer seckillOrderConsumer(ClientConfiguration connection,
                                      SeckillService seckill) throws ClientException {
        return new RocketMqTransport(connection, TradeEvents.SECKILL_ORDER_TOPIC)
                .subscribe(TradeEvents.SECKILL_ORDER_GROUP, Set.of(TradeEvents.SECKILL_ORDER), seckill::receive);
    }

    @Bean
    OrderSubscriptions orderSubscriptions(ObjectProvider<PushConsumer> orderInventoryResultsConsumer,
                                          ObjectProvider<PushConsumer> orderPaymentResultsConsumer,
                                          ObjectProvider<PushConsumer> seckillOrderConsumer) {
        return new OrderSubscriptions(orderInventoryResultsConsumer, orderPaymentResultsConsumer, seckillOrderConsumer);
    }

    public record OrderSubscriptions(ObjectProvider<PushConsumer> invResults,
                                     ObjectProvider<PushConsumer> payResults,
                                     ObjectProvider<PushConsumer> seckillOrders) {
        @Scheduled(fixedDelay = 5000)
        void subscribe() {
            invResults.getObject();
            payResults.getObject();
            seckillOrders.getObject();
        }
    }
}
