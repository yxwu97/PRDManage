package com.prdmanage.module.auth;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.RedisKeys;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
class JwtSessions {

    private static final String ISSUER = "prdmanage";
    private final StringRedisTemplate redis;
    private final RedisKeys keys;
    private final BusinessClock clock;
    private final Duration ttl;
    private final SecretKey signingKey;
    private final JwtParser parser;

    JwtSessions(StringRedisTemplate redis, RedisKeys keys, BusinessClock clock,
                @Value("${prdmanage.auth.jwt-secret:}") String configuredKey,
                @Value("${prdmanage.auth.session-ttl:8h}") Duration ttl) {
        if (ttl.compareTo(Duration.ofSeconds(1)) < 0) {
            throw new IllegalArgumentException("会话有效期至少为一秒");
        }
        this.redis = redis;
        this.keys = keys;
        this.clock = clock;
        this.ttl = ttl;
        this.signingKey = signingKey(configuredKey);
        this.parser = Jwts.parser().verifyWith(signingKey)
                .requireIssuer(ISSUER).clock(() -> Date.from(clock.now())).build();
    }

    OpenedSession open(Account account) {
        String sid = UUID.randomUUID().toString();
        Instant now = clock.now();
        Instant expiresAt = now.plus(ttl).truncatedTo(ChronoUnit.SECONDS);
        String token = Jwts.builder().issuer(ISSUER).id(sid).subject(Long.toString(account.id()))
                .claim("epoch", Long.toString(account.sessionEpoch()))
                .issuedAt(Date.from(now)).expiration(Date.from(expiresAt))
                .signWith(signingKey, Jwts.SIG.HS256).compact();
        try {
            redis.opsForValue().set(keys.key("session:" + sid), sessionValue(account.id(), account.sessionEpoch()),
                    Duration.between(now, expiresAt));
        } catch (DataAccessException exception) {
            throw AuthFailure.sessionStoreUnavailable();
        }
        return new OpenedSession(token, expiresAt);
    }

    SessionClaims verify(String token) {
        SessionClaims claims = parse(token);
        String value;
        try {
            value = redis.opsForValue().get(keys.key("session:" + claims.sessionId()));
        } catch (DataAccessException exception) {
            throw AuthFailure.sessionStoreUnavailable();
        }
        if (!sessionValue(claims.userId(), claims.epoch()).equals(value)) {
            throw AuthFailure.sessionExpired();
        }
        return claims;
    }

    void close(String authorization) {
        String token = bearer(authorization);
        if (token == null) {
            return;
        }
        SessionClaims claims;
        try {
            claims = parse(token);
        } catch (ApiException failure) {
            // A missing or expired session is already logged out.
            return;
        }
        try {
            redis.delete(keys.key("session:" + claims.sessionId()));
        } catch (DataAccessException exception) {
            throw AuthFailure.sessionStoreUnavailable();
        }
    }

    private SessionClaims parse(String token) {
        if (token.length() > 2048) {
            throw AuthFailure.sessionExpired();
        }
        try {
            var verified = parser.parseSignedClaims(token);
            var claims = verified.getPayload();
            long userId = Long.parseLong(claims.getSubject());
            long epoch = Long.parseLong(claims.get("epoch", String.class));
            UUID sessionId = UUID.fromString(claims.getId());
            if (!Jwts.SIG.HS256.getId().equals(verified.getHeader().getAlgorithm())
                    || userId <= 0 || epoch < 0 || claims.getExpiration() == null) {
                throw AuthFailure.sessionExpired();
            }
            return new SessionClaims(userId, epoch, sessionId.toString());
        } catch (JwtException | IllegalArgumentException | NullPointerException exception) {
            throw AuthFailure.sessionExpired();
        }
    }

    static String bearer(String authorization) {
        if (authorization != null && authorization.length() > 7
                && authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return authorization.substring(7);
        }
        return null;
    }

    private static SecretKey signingKey(String configured) {
        if (configured.isBlank()) {
            byte[] ephemeral = new byte[32];
            new SecureRandom().nextBytes(ephemeral);
            return new SecretKeySpec(ephemeral, "HmacSHA256");
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(configured);
        } catch (IllegalArgumentException ignored) {
            throw new IllegalArgumentException("JWT 签名密钥须符合标准 Base64 格式");
        }
        if (decoded.length < 32) {
            throw new IllegalArgumentException("JWT 签名密钥须包含至少 32 字节");
        }
        return new SecretKeySpec(decoded, "HmacSHA256");
    }

    private static String sessionValue(long userId, long epoch) {
        return userId + ":" + epoch;
    }

    record OpenedSession(String token, Instant expiresAt) {
    }

    record SessionClaims(long userId, long epoch, String sessionId) {
    }
}
