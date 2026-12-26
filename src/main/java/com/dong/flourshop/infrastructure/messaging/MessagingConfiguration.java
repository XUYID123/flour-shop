package com.dong.flourshop.infrastructure.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.rocketmq.client.apis.ClientConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;

/**
 * 装配 Outbox/Inbox 持久化组件与按配置开关启用的 RocketMQ 5.x 连接配置。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RocketMqProperties.class)
public class MessagingConfiguration {

    @Bean
    @ConditionalOnMissingBean
    TradeEvents tradeEvents(ObjectMapper objectMapper) {
        return new TradeEvents(objectMapper);
    }

    @Bean
    @ConditionalOnBean({DataSource.class, PlatformTransactionManager.class})
    @ConditionalOnMissingBean
    JdbcMessageOutbox jdbcMessageOutbox(DataSource dataSource, PlatformTransactionManager transactionManager) {
        return new JdbcMessageOutbox(dataSource, transactionManager);
    }

    @Bean
    @ConditionalOnBean({DataSource.class, PlatformTransactionManager.class})
    @ConditionalOnMissingBean
    JdbcMessageInbox jdbcMessageInbox(DataSource dataSource, PlatformTransactionManager transactionManager) {
        return new JdbcMessageInbox(dataSource, transactionManager);
    }

    @Bean
    @ConditionalOnProperty(prefix = "flour.rocketmq", name = "enabled", havingValue = "true")
    @ConditionalOnMissingBean
    ClientConfiguration rocketMqClientConfiguration(RocketMqProperties properties) {
        return RocketMqConnection.configure(
                properties.endpoints(),
                properties.tls(),
                properties.accessKey(),
                properties.secretKey());
    }
}
