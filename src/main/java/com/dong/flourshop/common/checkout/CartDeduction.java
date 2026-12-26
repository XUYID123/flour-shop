package com.dong.flourshop.common.checkout;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * 订单预占成功后扣减购物车的稳定幂等指令与规范指纹。
 */
public record CartDeduction(UUID orderNo, String userId, List<PurchaseItems.Item> items) {

    public String fingerprint() {
        if (orderNo == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        var content = new StringBuilder().append(orderNo).append(':').append(PurchaseItems.positiveId(userId));
        PurchaseItems.validated(items).forEach((id, quantity) -> content.append('|').append(id).append(':').append(quantity));
        return sha256(content.toString());
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }
}
