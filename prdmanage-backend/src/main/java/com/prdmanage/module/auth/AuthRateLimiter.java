package com.prdmanage.module.auth;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.RedisKeys;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
class AuthRateLimiter {

    private static final DefaultRedisScript<Long> WINDOW = new DefaultRedisScript<>("""
            local count = redis.call('INCR', KEYS[1])
            if count == 1 or redis.call('PTTL', KEYS[1]) < 0 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            if count > tonumber(ARGV[2]) then
                return math.max(1, redis.call('PTTL', KEYS[1]))
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;
    private final RedisKeys keys;
    private final String windowMillis;
    private final int loginAccount;
    private final int loginIp;
    private final int passwordAccount;

    AuthRateLimiter(StringRedisTemplate redis, RedisKeys keys,
                    @Value("${prdmanage.auth.limit-window:15m}") Duration window,
                    @Value("${prdmanage.auth.login-account-limit:10}") int loginAccount,
                    @Value("${prdmanage.auth.login-ip-limit:60}") int loginIp,
                    @Value("${prdmanage.auth.password-account-limit:10}") int passwordAccount) {
        if (window.toMillis() < 1 || Math.min(Math.min(loginAccount, loginIp), passwordAccount) < 1) {
            throw new IllegalArgumentException("认证限流窗口和次数应大于零");
        }
        this.redis = redis;
        this.keys = keys;
        this.windowMillis = Long.toString(window.toMillis());
        this.loginAccount = loginAccount;
        this.loginIp = loginIp;
        this.passwordAccount = passwordAccount;
    }

    void login(String userNo, String ip) {
        apply(Math.max(increment("login-ip", ip, loginIp), increment("login-account", userNo, loginAccount)));
    }

    void changePassword(long userId) {
        apply(increment("password-account", Long.toString(userId), passwordAccount));
    }

    private long increment(String category, String value, int limit) {
        String key = keys.key("rate:" + category + ":" + AuthDigests.keyDigest(value));
        try {
            Long retryMillis = redis.execute(WINDOW, List.of(key), windowMillis, Integer.toString(limit));
            if (retryMillis == null) {
                throw AuthFailure.sessionStoreUnavailable();
            }
            return retryMillis;
        } catch (DataAccessException exception) {
            throw AuthFailure.sessionStoreUnavailable();
        }
    }

    private void apply(long retryMillis) {
        if (retryMillis > 0) {
            long retryAfter = (retryMillis + 999) / 1000;
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "请求过于频繁",
                    Map.of(), retryAfter);
        }
    }
}
