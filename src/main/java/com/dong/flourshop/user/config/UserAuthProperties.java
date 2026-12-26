package com.dong.flourshop.user.config;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties("flour.user.auth")
public record UserAuthProperties(
        @DefaultValue("7d") @NotNull @DurationMin(minutes = 1) @DurationMax(days = 30) Duration refreshTtl,
        @DefaultValue("flour:auth") @Pattern(regexp = "[A-Za-z0-9:_-]{1,64}") String keyPrefix) {
}
