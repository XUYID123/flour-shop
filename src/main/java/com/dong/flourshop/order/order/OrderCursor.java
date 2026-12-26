package com.dong.flourshop.order.order;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

public record OrderCursor(Instant createdAt, long id) {
    static OrderCursor parse(String token, long userId, String status) {
        if (token == null || token.isBlank()) {
            return null;
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            String[] parts = raw.split("\\|", 4);
            if (parts.length != 4 || Long.parseLong(parts[0]) != userId
                    || !parts[1].equals(status == null ? "-" : status)) {
                throw new IllegalArgumentException();
            }
            return new OrderCursor(Instant.ofEpochMilli(Long.parseLong(parts[2])), Long.parseLong(parts[3]));
        } catch (IllegalArgumentException invalid) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
    }

    String encode(long userId, String status) {
        String raw = userId + "|" + (status == null ? "-" : status) + "|" + createdAt.toEpochMilli() + "|" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }
}
