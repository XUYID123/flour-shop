package com.dong.flourshop.infrastructure.security;

import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * 从受控文件/类路径加载 RSA PEM 公私钥并强制最小密钥长度 2048 位。
 */
public final class RsaKeyLoader {
    private RsaKeyLoader() { }

    public static RSAPublicKey loadPublicKey(ResourceLoader loader, String location) {
        byte[] der = readPemBody(loader, location, "PUBLIC KEY");
        try {
            RSAPublicKey key = (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
            if (key.getModulus().bitLength() < 2048) {
                throw new IllegalArgumentException("RSA public key must be at least 2048 bits");
            }
            return key;
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("Cannot parse RSA public key from " + location, error);
        }
    }

    public static RSAPrivateKey loadPrivateKey(ResourceLoader loader, String location) {
        byte[] der = readPemBody(loader, location, "PRIVATE KEY");
        try {
            RSAPrivateKey key = (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
            if (key.getModulus().bitLength() < 2048) {
                throw new IllegalArgumentException("RSA private key must be at least 2048 bits");
            }
            return key;
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("Cannot parse RSA private key from " + location, error);
        }
    }

    private static byte[] readPemBody(ResourceLoader loader, String location, String label) {
        if (location == null || location.isBlank()) {
            throw new IllegalArgumentException("Missing RSA " + label + " location");
        }
        Resource resource = loader.getResource(location);
        try {
            String pem = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            String stripped = pem
                    .replace("-----BEGIN " + label + "-----", "")
                    .replace("-----END " + label + "-----", "")
                    .replaceAll("\\s+", "");
            return Base64.getDecoder().decode(stripped);
        } catch (IOException | IllegalArgumentException error) {
            throw new IllegalStateException("Cannot read RSA " + label + " from " + location, error);
        }
    }
}
