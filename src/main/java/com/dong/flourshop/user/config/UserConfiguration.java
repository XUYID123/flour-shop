package com.dong.flourshop.user.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * user 领域基础装配：BCrypt 密码编码器与配置属性绑定。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({AddressProperties.class, UserAuthProperties.class})
public class UserConfiguration {

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
