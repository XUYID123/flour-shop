package com.dong.flourshop.pay.payment;

import com.dong.flourshop.common.checkout.PaymentContext;
import com.dong.flourshop.common.checkout.PaymentContextProvider;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.infrastructure.messaging.JdbcMessageInbox;
import com.dong.flourshop.infrastructure.messaging.JdbcMessageOutbox;
import com.dong.flourshop.infrastructure.messaging.MessageEvent;
import com.dong.flourshop.infrastructure.messaging.TradeEvents;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WechatPayV3Tests {
    private static final String API_V3_KEY = "0123456789abcdef0123456789abcdef";
    private static final String APP_ID = "wx_test_appid";
    private static final String MCH_ID = "1900000001";
    private static KeyPair merchantKeys;
    private static KeyPair platformKeys;

    @BeforeAll
    static void initKeys() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        merchantKeys = gen.generateKeyPair();
        platformKeys = gen.generateKeyPair();
    }

    private static byte[] encryptAndBuildBody(ObjectMapper json, String eventId, String outTradeNo,
                                              String txId, long amountFen, String nonce, String aad) throws Exception {
        String plainJson = json.writeValueAsString(Map.of(
                "appid", APP_ID,
                "mchid", MCH_ID,
                "out_trade_no", outTradeNo,
                "transaction_id", txId,
                "trade_state", "SUCCESS",
                "success_time", OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS).toString(),
                "amount", Map.of("total", amountFen, "currency", "CNY")
        ));
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,
                new SecretKeySpec(API_V3_KEY.getBytes(StandardCharsets.UTF_8), "AES"),
                new GCMParameterSpec(128, nonce.getBytes(StandardCharsets.UTF_8)));
        cipher.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
        String ciphertext = Base64.getEncoder().encodeToString(cipher.doFinal(plainJson.getBytes(StandardCharsets.UTF_8)));
        return json.writeValueAsBytes(Map.of(
                "id", eventId,
                "event_type", "TRANSACTION.SUCCESS",
                "resource", Map.of(
                        "algorithm", "AEAD_AES_256_GCM",
                        "ciphertext", ciphertext,
                        "nonce", nonce,
                        "associated_data", aad
                )
        ));
    }

    private static String sign(byte[] body, String ts, String nonce) throws Exception {
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(platformKeys.getPrivate());
        s.update((ts + "\n" + nonce + "\n").getBytes(StandardCharsets.UTF_8));
        s.update(body);
        s.update((byte) '\n');
        return Base64.getEncoder().encodeToString(s.sign());
    }

    @Test
    void wechatV3CodecVerifiesDecryptsRejectsTamperAndSignsJsapiParams() throws Exception {
        ObjectMapper json = new ObjectMapper();
        WechatPayV3Codec codec = new WechatPayV3Codec(
                json, APP_ID, MCH_ID, API_V3_KEY, merchantKeys.getPrivate(), platformKeys.getPublic());

        byte[] body = encryptAndBuildBody(json, "evt-wx-01", "pay-wx-01", "wx-txn-01",
                3600L, "1234567890ab", "transaction");
        String ts = Long.toString(Instant.now().getEpochSecond());
        String nonce = "nonce-001";
        String sig = sign(body, ts, nonce);

        var verified = codec.verifyAndDecrypt(body, ts, nonce, sig);
        assertEquals("pay-wx-01", verified.payload().paymentNo());
        assertEquals("wx-txn-01", verified.payload().providerTransactionNo());
        assertEquals(3600L, verified.payload().amountFen());

        // Tampered signature must fail with BAD_CALLBACK
        BusinessException err = assertThrows(BusinessException.class,
                () -> codec.verifyAndDecrypt(body, ts, "other-nonce", sig));
        assertEquals(ErrorCode.BAD_CALLBACK.name(), err.getBusinessCode());

        // JSAPI params signing
        var params = codec.signJsapiParams("wx-prepay-123");
        assertEquals("prepay_id=wx-prepay-123", params.packageValue());
        assertEquals("RSA", params.signType());
        assertNotNull(params.paySign());
    }

    @Test
    void corporateTransferCreatesOfflinePendingSessionAndAdminConfirms() {
        ObjectMapper json = new ObjectMapper();
        MockCallbackCodec mockCodec = new MockCallbackCodec(json, "0123456789abcdef0123456789abcdef-mock-secret", "flour-mock-merchant");
        PaymentStore store = mock(PaymentStore.class);
        PaymentContextProvider contexts = mock(PaymentContextProvider.class);
        TradeEvents events = new TradeEvents(json);
        JdbcMessageOutbox outbox = mock(JdbcMessageOutbox.class);
        JdbcMessageInbox inbox = mock(JdbcMessageInbox.class);
        PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
        when(tx.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        var service = new PaymentService(store, contexts, mockCodec, null, new WechatPayProperties(
                false, "", "", "", "", "", "", "", "对公账号6222", "月结账期30天"),
                events, outbox, inbox, tx, "SYNC", 2000L);

        Instant expiry = Instant.now().plusSeconds(900).truncatedTo(ChronoUnit.MILLIS);
        when(store.byRequest(10L, "idem-key-offline-0001")).thenReturn(null);
        when(contexts.load(10L, "ord-off-1")).thenReturn(new PaymentContext(
                "ord-off-1", "10", 50000L, "CNY", "UNPAID", OffsetDateTime.ofInstant(expiry, ZoneOffset.UTC)));
        var control = new PaymentStore.Control("ord-off-1", 10L, 50000L, "CNY", "OPEN", false, null);
        var pendingSession = new PaymentStore.Session("pay-off-1", "ord-off-1", 10L, "CORPORATE_TRANSFER",
                null, "AWAITING_OFFLINE_CONFIRM", 50000L, "CNY", expiry, null, null, null);
        when(store.claim("ord-off-1", 10L, 50000L, "CNY")).thenReturn(control);
        when(store.byOrder("ord-off-1")).thenReturn(null).thenReturn(pendingSession);
        when(store.byNumber(anyString())).thenReturn(pendingSession);

        var created = service.create(10L, "ord-off-1", "CORPORATE_TRANSFER", "idem-key-offline-0001");
        assertEquals("AWAITING_OFFLINE_CONFIRM", created.data().status());
        assertEquals("CORPORATE_TRANSFER", created.data().provider());
        verify(contexts).markOfflinePending("ord-off-1", "CORPORATE_TRANSFER");

        // Admin confirms offline payment
        var paidSession = new PaymentStore.Session("pay-off-1", "ord-off-1", 10L, "CORPORATE_TRANSFER",
                null, "SUCCEEDED", 50000L, "CNY", expiry, "BANK-REF-001", "BANK-REF-001", Instant.now());
        when(store.lock("ord-off-1")).thenReturn(control);
        when(store.byOrder("ord-off-1")).thenReturn(pendingSession);
        when(store.byNumber("pay-off-1")).thenReturn(paidSession);

        var confirmed = service.confirmOfflinePayment("ord-off-1", "BANK-REF-001");
        assertEquals("SUCCEEDED", confirmed.status());
        verify(store).confirmOffline(eq("ord-off-1"), eq("pay-off-1"), eq("BANK-REF-001"), any(Instant.class));
        verify(outbox).enqueue(eq(TradeEvents.PAYMENT_RESULT_TOPIC), eq(TradeEvents.PAYMENT_SUCCEEDED),
                eq("ord-off-1"), any(MessageEvent.class));
    }
}
