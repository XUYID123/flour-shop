package com.dong.flourshop.infrastructure.messaging;

import org.apache.rocketmq.client.apis.ClientConfiguration;
import org.apache.rocketmq.client.apis.StaticSessionCredentialsProvider;

import java.time.Duration;

/**
 * RocketMQ 5.x gRPC 客户端连接配置工厂；携带凭据时强制启用 TLS。
 */
public final class RocketMqConnection {
    private RocketMqConnection() { }

    public static ClientConfiguration configure(String endpoints, boolean tls, String accessKey, String secretKey) {
        String ak = accessKey == null ? "" : accessKey;
        String sk = secretKey == null ? "" : secretKey;
        if (ak.isBlank() != sk.isBlank() || (!tls && !ak.isBlank())) {
            throw new IllegalArgumentException("RocketMQ credentials require both keys and TLS");
        }
        var client = ClientConfiguration.newBuilder()
                .setEndpoints(endpoints)
                .enableSsl(tls)
                .setRequestTimeout(Duration.ofSeconds(5));
        if (!ak.isBlank()) {
            client.setCredentialProvider(new StaticSessionCredentialsProvider(ak, sk));
        }
        return client.build();
    }
}
