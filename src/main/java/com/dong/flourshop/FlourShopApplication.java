package com.dong.flourshop;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class FlourShopApplication {

    public static void main(String[] args) {
        SpringApplication.run(FlourShopApplication.class, args);
    }
}
