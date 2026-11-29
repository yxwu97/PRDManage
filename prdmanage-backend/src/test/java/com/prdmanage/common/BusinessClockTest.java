package com.prdmanage.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class BusinessClockTest {

    @Test
    void derivesTheShanghaiDateFromTheSameUtcInstant() {
        var instant = Instant.parse("2026-11-26T16:00:00.123456Z");
        var clock = new BusinessClock(Clock.fixed(instant, ZoneOffset.UTC));

        assertThat(clock.now()).isEqualTo(Instant.parse("2026-11-26T16:00:00.123Z"));
        assertThat(clock.utcDateTime()).isEqualTo(LocalDateTime.of(2026, 11, 26, 16, 0, 0, 123_000_000));
        assertThat(clock.businessDate()).isEqualTo(LocalDate.of(2026, 11, 27));
    }
}
