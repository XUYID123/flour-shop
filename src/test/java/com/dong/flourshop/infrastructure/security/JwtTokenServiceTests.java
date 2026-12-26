package com.dong.flourshop.infrastructure.security;

import com.dong.flourshop.common.exception.BusinessException;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenServiceTests {
    private static RSAPrivateKey privateKey;
    private static RSAPublicKey publicKey;
    private static RSAPrivateKey otherPrivateKey;

    @BeforeAll
    static void generateKeys() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        KeyPair pair = gen.generateKeyPair();
        privateKey = (RSAPrivateKey) pair.getPrivate();
        publicKey = (RSAPublicKey) pair.getPublic();
        otherPrivateKey = (RSAPrivateKey) gen.generateKeyPair().getPrivate();
    }

    @Test
    void signsAndVerifiesValidToken() {
        Instant now = Instant.parse("2026-12-27T00:00:00Z");
        var props = new SecurityProperties.Jwt("", "", "flour-shop-user", "flour-shop-api",
                Duration.ofMinutes(15), Duration.ofSeconds(30), 8192);
        var service = new JwtTokenService(privateKey, publicKey, props, Clock.fixed(now, ZoneOffset.UTC));

        String token = service.generateAccessToken(1001L, "miller_01");
        JwtTokenService.TokenIdentity identity = service.parseAccessToken(token);
        assertThat(identity.userId()).isEqualTo(1001L);
        assertThat(identity.username()).isEqualTo("miller_01");
    }

    @Test
    void distinguishesExpiredFromInvalidTokenAndRejectsEmbeddedRoles() {
        Instant issued = Instant.parse("2026-12-27T00:00:00Z");
        var props = new SecurityProperties.Jwt("", "", "flour-shop-user", "flour-shop-api",
                Duration.ofMinutes(15), Duration.ofSeconds(30), 8192);
        var issuer = new JwtTokenService(privateKey, publicKey, props, Clock.fixed(issued, ZoneOffset.UTC));
        String token = issuer.generateAccessToken(1001L, "miller_01");

        var expiredClock = Clock.fixed(issued.plus(Duration.ofMinutes(20)), ZoneOffset.UTC);
        var verifierLater = new JwtTokenService(publicKey, props, expiredClock);
        assertThatThrownBy(() -> verifierLater.parseAccessToken(token))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("ACCESS_TOKEN_EXPIRED");

        String forged = Jwts.builder()
                .issuer("flour-shop-user")
                .subject("1001")
                .audience().add("flour-shop-api").and()
                .issuedAt(Date.from(issued))
                .expiration(Date.from(issued.plusSeconds(900)))
                .claim("userId", "1001")
                .claim("username", "miller_01")
                .signWith(otherPrivateKey, Jwts.SIG.RS256)
                .compact();
        assertThatThrownBy(() -> issuer.parseAccessToken(forged))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("INVALID_ACCESS_TOKEN");

        String withRoles = Jwts.builder()
                .issuer("flour-shop-user")
                .subject("1001")
                .audience().add("flour-shop-api").and()
                .issuedAt(Date.from(issued))
                .expiration(Date.from(issued.plusSeconds(900)))
                .claim("userId", "1001")
                .claim("username", "miller_01")
                .claim("roles", List.of("ADMIN"))
                .signWith(privateKey, Jwts.SIG.RS256)
                .compact();
        assertThatThrownBy(() -> issuer.parseAccessToken(withRoles))
                .isInstanceOf(BusinessException.class)
                .extracting("businessCode").isEqualTo("INVALID_ACCESS_TOKEN");
    }
}
