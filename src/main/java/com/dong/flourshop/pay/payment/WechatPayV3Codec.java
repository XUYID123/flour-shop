package com.dong.flourshop.pay.payment;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.infrastructure.messaging.TradeEvents;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/**
 * 微信支付 V3（JSAPI）验签、AEAD_AES_256_GCM 解密与小程序拉起参数签名器：
 * - 严格校验证书/公钥 RSA-SHA256 签名；
 * - 严格限制 5 分钟回调时间窗防重放；
 * - 解密与验签均在数据库事务外执行。
 */
public class WechatPayV3Codec {
    private static final int MAX_BYTES = 32 * 1024;
    private static final int GCM_TAG_BITS = 128;

    private final ObjectMapper json;
    private final String appId;
    private final String mchId;
    private final byte[] apiV3Key;
    private final PrivateKey merchantPrivateKey;
    private final PublicKey platformPublicKey;

    public WechatPayV3Codec(ObjectMapper json,
                            String appId,
                            String mchId,
                            String apiV3Key,
                            PrivateKey merchantPrivateKey,
                            PublicKey platformPublicKey) {
        if (appId == null || appId.isBlank() || mchId == null || mchId.isBlank()
                || apiV3Key == null || apiV3Key.getBytes(StandardCharsets.UTF_8).length != 32
                || merchantPrivateKey == null || platformPublicKey == null) {
            throw new IllegalArgumentException("Invalid WeChat Pay V3 codec configuration (apiV3Key must be 32 UTF-8 bytes)");
        }
        this.json = json;
        this.appId = appId;
        this.mchId = mchId;
        this.apiV3Key = apiV3Key.getBytes(StandardCharsets.UTF_8);
        this.merchantPrivateKey = merchantPrivateKey;
        this.platformPublicKey = platformPublicKey;
    }

    public VerifiedNotification verifyAndDecrypt(byte[] rawBody, String timestamp, String nonce, String signatureBase64) {
        if (rawBody == null || rawBody.length == 0 || rawBody.length > MAX_BYTES
                || timestamp == null || !timestamp.matches("[0-9]{1,12}")
                || nonce == null || nonce.isBlank() || nonce.length() > 128
                || signatureBase64 == null || signatureBase64.isBlank()) {
            throw bad();
        }
        long now = Instant.now().getEpochSecond();
        long sent = Long.parseLong(timestamp);
        if (sent < now - 300 || sent > now + 300) {
            throw bad();
        }
        verifySignature(rawBody, timestamp, nonce, signatureBase64);

        try {
            JsonNode envelope = json.readTree(rawBody);
            String eventId = envelope.path("id").asText("");
            String eventType = envelope.path("event_type").asText("");
            if (!TradeEvents.validOrderNo(eventId) || !"TRANSACTION.SUCCESS".equals(eventType)) {
                throw bad();
            }
            JsonNode resource = envelope.path("resource");
            String algorithm = resource.path("algorithm").asText("");
            String ciphertext = resource.path("ciphertext").asText("");
            String resourceNonce = resource.path("nonce").asText("");
            String associatedData = resource.path("associated_data").asText("");
            if (!"AEAD_AES_256_GCM".equals(algorithm) || ciphertext.isBlank() || resourceNonce.isBlank()) {
                throw bad();
            }
            byte[] plaintext = decryptAesGcm(ciphertext, resourceNonce, associatedData);
            JsonNode tx = json.readTree(plaintext);
            String outTradeNo = tx.path("out_trade_no").asText("");
            String transactionId = tx.path("transaction_id").asText("");
            String tradeState = tx.path("trade_state").asText("");
            String respAppId = tx.path("appid").asText("");
            String respMchId = tx.path("mchid").asText("");
            String currency = tx.path("amount").path("currency").asText("");
            long totalFen = tx.path("amount").path("total").asLong(-1);
            String successTime = tx.path("success_time").asText("");

            if (!appId.equals(respAppId) || !mchId.equals(respMchId)
                    || !"SUCCESS".equals(tradeState) || !"CNY".equals(currency)
                    || !TradeEvents.validOrderNo(outTradeNo) || !TradeEvents.validOrderNo(transactionId)
                    || totalFen < 0 || totalFen > 1_000_000_000L || successTime.isBlank()) {
                throw bad();
            }
            Instant paidAt = OffsetDateTime.parse(successTime).toInstant();
            if (paidAt.isAfter(Instant.now().plusSeconds(300))) {
                throw bad();
            }
            var payload = new MockCallbackCodec.Payload(
                    eventId, outTradeNo, transactionId, mchId, totalFen, currency, "SUCCEEDED", paidAt.toString());
            return new VerifiedNotification(payload, nonce, sha256(rawBody));
        } catch (BusinessException ex) {
            throw ex;
        } catch (IOException | java.time.DateTimeException | IllegalArgumentException ex) {
            throw bad();
        }
    }

    public PaymentViews.ClientParams signJsapiParams(String prepayId) {
        String timeStamp = Long.toString(Instant.now().getEpochSecond());
        String nonceStr = UUID.randomUUID().toString().replace("-", "");
        String packageVal = "prepay_id=" + prepayId;
        String message = appId + "\n" + timeStamp + "\n" + nonceStr + "\n" + packageVal + "\n";
        try {
            Signature signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(merchantPrivateKey);
            signer.update(message.getBytes(StandardCharsets.UTF_8));
            String paySign = Base64.getEncoder().encodeToString(signer.sign());
            return PaymentViews.ClientParams.wechatJsapi(timeStamp, nonceStr, packageVal, "RSA", paySign);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to sign WeChat JSAPI paySign", ex);
        }
    }

    private void verifySignature(byte[] rawBody, String timestamp, String nonce, String signatureBase64) {
        try {
            Signature verifier = Signature.getInstance("SHA256withRSA");
            verifier.initVerify(platformPublicKey);
            verifier.update((timestamp + "\n" + nonce + "\n").getBytes(StandardCharsets.UTF_8));
            verifier.update(rawBody);
            verifier.update((byte) '\n');
            byte[] signatureBytes = Base64.getDecoder().decode(signatureBase64);
            if (!verifier.verify(signatureBytes)) {
                throw bad();
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw bad();
        }
    }

    private byte[] decryptAesGcm(String ciphertextBase64, String resourceNonce, String associatedData) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            SecretKeySpec key = new SecretKeySpec(apiV3Key, "AES");
            GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_BITS, resourceNonce.getBytes(StandardCharsets.UTF_8));
            cipher.init(Cipher.DECRYPT_MODE, key, spec);
            if (associatedData != null && !associatedData.isEmpty()) {
                cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
            }
            return cipher.doFinal(Base64.getDecoder().decode(ciphertextBase64));
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw bad();
        }
    }

    private static String sha256(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    static BusinessException bad() {
        return new BusinessException(ErrorCode.BAD_CALLBACK);
    }

    public record VerifiedNotification(MockCallbackCodec.Payload payload, String nonce, String digest) { }
}
