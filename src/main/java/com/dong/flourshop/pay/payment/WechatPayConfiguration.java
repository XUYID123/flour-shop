package com.dong.flourshop.pay.payment;

import com.dong.flourshop.infrastructure.security.RsaKeyLoader;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ResourceLoader;

import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WechatPayProperties.class)
public class WechatPayConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "flour.pay.wechat", name = "enabled", havingValue = "true")
    @ConditionalOnMissingBean(WechatPayV3Codec.class)
    WechatPayV3Codec wechatPayV3Codec(ObjectMapper json, WechatPayProperties props, ResourceLoader resourceLoader) {
        RSAPrivateKey merchantPrivateKey = RsaKeyLoader.loadPrivateKey(resourceLoader, props.merchantPrivateKeyLocation());
        RSAPublicKey platformPublicKey = RsaKeyLoader.loadPublicKey(resourceLoader, props.platformPublicKeyLocation());
        return new WechatPayV3Codec(json, props.appId(), props.mchId(), props.apiV3Key(),
                merchantPrivateKey, platformPublicKey);
    }
}
