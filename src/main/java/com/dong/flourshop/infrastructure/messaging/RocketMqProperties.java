package com.dong.flourshop.infrastructure.messaging;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * RocketMQ 5.x 连接与 Outbox 投递器配置。
 */
@Validated
@ConfigurationProperties(prefix = "flour.rocketmq")
public record RocketMqProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("127.0.0.1:8081") @NotBlank String endpoints,
        @DefaultValue("false") boolean tls,
        @DefaultValue("") String accessKey,
        @DefaultValue("") String secretKey,
        @DefaultValue("2") @Min(1) @Max(8) int outboxWorkers,
        @DefaultValue("250") @Min(50) @Max(5000) int outboxPollMs) {
}
