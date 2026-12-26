package com.dong.flourshop.pay.payment;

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
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.Set;

/**
 * 按 flour.rocketmq.enabled 开关且 PaymentService 可用时启用的支付域消息通道及消费者。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "flour.rocketmq", name = "enabled", havingValue = "true")
@ConditionalOnBean(PaymentService.class)
public class PaymentMessagingConfiguration {

    @Bean
    RocketMqTransport paymentResultTransport(ClientConfiguration connection) {
        return new RocketMqTransport(connection, TradeEvents.PAYMENT_RESULT_TOPIC);
    }

    @Bean(destroyMethod = "close")
    @Lazy
    Producer paymentResultProducer(RocketMqTransport paymentResultTransport) throws ClientException {
        return paymentResultTransport.openProducer();
    }

    @Bean
    OutboxWorkers paymentResultRelay(JdbcMessageOutbox outbox,
                                     RocketMqTransport paymentResultTransport,
                                     ObjectProvider<Producer> paymentResultProducer,
                                     RocketMqProperties properties) {
        return new OutboxWorkers(
                outbox,
                TradeEvents.PAYMENT_RESULT_TOPIC,
                (tag, event) -> paymentResultTransport.send(paymentResultProducer.getObject(), tag, event),
                properties.outboxWorkers(),
                properties.outboxPollMs());
    }

    @Bean(destroyMethod = "close")
    @Lazy
    PushConsumer paymentCommandConsumer(ClientConfiguration connection,
                                        PaymentService payments) throws ClientException {
        return new RocketMqTransport(connection, TradeEvents.PAYMENT_COMMAND_TOPIC)
                .subscribe(TradeEvents.PAYMENT_GROUP,
                        Set.of(TradeEvents.PAYMENT_CLOSE, TradeEvents.PAYMENT_REFUND),
                        payments::receive);
    }

    @Bean
    PaymentSubscriptions paymentSubscriptions(ObjectProvider<PushConsumer> paymentCommandConsumer) {
        return new PaymentSubscriptions(paymentCommandConsumer);
    }

    public record PaymentSubscriptions(ObjectProvider<PushConsumer> commandConsumer) {
        @Scheduled(fixedDelay = 5000)
        void subscribe() {
            commandConsumer.getObject();
        }
    }
}
