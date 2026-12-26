package com.dong.flourshop.infrastructure.security;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;

import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.Objects;
import java.util.UUID;

/**
 * JJWT 0.12.7 RS256 访问令牌签发与验签服务：仅绑定固定算法与 2048+ 位密钥，拒绝在 JWT 中夹带权限声明。
 */
public class JwtTokenService {
    private final RSAPrivateKey privateKey;
    private final SecurityProperties.Jwt properties;
    private final Clock clock;
    private final JwtParser parser;

    public JwtTokenService(RSAPublicKey publicKey, SecurityProperties.Jwt properties, Clock clock) {
        this(null, publicKey, properties, clock);
    }

    public JwtTokenService(RSAPrivateKey privateKey, RSAPublicKey publicKey,
                           SecurityProperties.Jwt properties, Clock clock) {
        Objects.requireNonNull(publicKey, "publicKey");
        Objects.requireNonNull(properties, "properties");
        Objects.requireNonNull(clock, "clock");
        if (publicKey.getModulus().bitLength() < 2048) {
            throw new IllegalArgumentException("RSA public key must be at least 2048 bits");
        }
        if (privateKey != null && !privateKey.getModulus().equals(publicKey.getModulus())) {
            throw new IllegalArgumentException("RSA private key does not match public key");
        }
        this.privateKey = privateKey;
        this.properties = properties;
        this.clock = clock;
        this.parser = Jwts.parser()
                .verifyWith(publicKey)
                .requireIssuer(properties.issuer())
                .clock(() -> Date.from(clock.instant()))
                .clockSkewSeconds(properties.clockSkew().toSeconds())
                .sig().clear().add(Jwts.SIG.RS256).and()
                .build();
    }

    public String generateAccessToken(long userId, String username) {
        if (privateKey == null) {
            throw new IllegalStateException("RSA private key is not configured for signing");
        }
        if (userId <= 0 || username == null || !username.matches("[A-Za-z0-9_]{3,32}")) {
            throw new IllegalArgumentException("Invalid verified identity");
        }
        Instant now = clock.instant();
        return Jwts.builder()
                .issuer(properties.issuer())
                .subject(Long.toString(userId))
                .audience().add(properties.audience()).and()
                .id(UUID.randomUUID().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(properties.accessTtl())))
                .claim("userId", Long.toString(userId))
                .claim("username", username)
                .signWith(privateKey, Jwts.SIG.RS256)
                .compact();
    }

    public TokenIdentity parseAccessToken(String token) {
        try {
            if (token == null || token.isBlank() || token.length() > properties.maxTokenLength()
                    || !token.matches("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+")) {
                throw invalid();
            }
            Claims claims = parser.parseSignedClaims(token).getPayload();
            String subject = claims.getSubject();
            String userId = claims.get("userId", String.class);
            String username = claims.get("username", String.class);
            if (subject == null || !subject.matches("[1-9][0-9]{0,18}")
                    || !subject.equals(userId)
                    || username == null || !username.matches("[A-Za-z0-9_]{3,32}")
                    || claims.getExpiration() == null
                    || claims.getIssuedAt() == null
                    || claims.getAudience() == null || !claims.getAudience().contains(properties.audience())
                    || claims.containsKey("roles") || claims.containsKey("permissions")
                    || claims.containsKey("authorities")) {
                throw invalid();
            }
            return new TokenIdentity(Long.parseLong(subject), username);
        } catch (ExpiredJwtException error) {
            throw new BusinessException(ErrorCode.ACCESS_TOKEN_EXPIRED);
        } catch (JwtException | IllegalArgumentException error) {
            throw invalid();
        }
    }

    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.INVALID_ACCESS_TOKEN);
    }

    public record TokenIdentity(long userId, String username) { }
}
