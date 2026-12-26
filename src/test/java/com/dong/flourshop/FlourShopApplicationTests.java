package com.dong.flourshop;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FlourShopApplicationTests {

    @Test
    void applicationClassIsPresent() {
        assertThat(FlourShopApplication.class.getSimpleName()).isEqualTo("FlourShopApplication");
    }
}
