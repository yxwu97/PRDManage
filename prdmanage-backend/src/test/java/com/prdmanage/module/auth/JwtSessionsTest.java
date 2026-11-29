package com.prdmanage.module.auth;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.RedisKeys;
import java.time.Duration;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThatCode;

class JwtSessionsTest {

    @Test
    void initializesItsSignerAndVerifierForConfiguredAndEphemeralKeys() {
        String configured = Base64.getEncoder().encodeToString(new byte[48]);
        assertThatCode(() -> new JwtSessions(new StringRedisTemplate(), new RedisKeys("test:"),
                new BusinessClock(), configured, Duration.ofHours(8))).doesNotThrowAnyException();
        assertThatCode(() -> new JwtSessions(new StringRedisTemplate(), new RedisKeys("test:"),
                new BusinessClock(), "", Duration.ofHours(8))).doesNotThrowAnyException();
    }
}
