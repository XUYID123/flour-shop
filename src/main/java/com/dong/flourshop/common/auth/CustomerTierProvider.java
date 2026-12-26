package com.dong.flourshop.common.auth;

import java.util.Set;

/**
 * 解耦端口：由 user 域实现，供 product 与 order 域解析客户等级（散客 / VIP / 二批商）。
 */
@FunctionalInterface
public interface CustomerTierProvider {
    String ANONYMOUS = "ANON";
    String RETAIL = "RETAIL";
    String VIP = "VIP";
    String WHOLESALE = "WHOLESALE";
    Set<String> VALID_TIERS = Set.of(RETAIL, VIP, WHOLESALE);

    String resolveTier(long userId);

    static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return RETAIL;
        }
        String upper = raw.trim().toUpperCase();
        return VALID_TIERS.contains(upper) ? upper : RETAIL;
    }
}
