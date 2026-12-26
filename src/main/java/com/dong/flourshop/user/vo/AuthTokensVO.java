package com.dong.flourshop.user.vo;

public record AuthTokensVO(String accessToken, String refreshToken, String tokenType,
                           long expiresIn, long refreshExpiresIn, String userId, String username) {
    @Override
    public String toString() {
        return "AuthTokensVO[credentials=REDACTED]";
    }
}
