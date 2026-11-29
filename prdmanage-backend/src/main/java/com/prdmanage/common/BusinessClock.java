package com.prdmanage.common;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.springframework.stereotype.Component;

@Component
public class BusinessClock {

    public static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private final Clock clock;

    public BusinessClock() {
        this(Clock.systemUTC());
    }

    BusinessClock(Clock clock) {
        this.clock = clock;
    }

    public Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }

    public LocalDateTime utcDateTime() {
        return LocalDateTime.ofInstant(now(), ZoneOffset.UTC);
    }

    public LocalDate businessDate() {
        return LocalDate.ofInstant(now(), BUSINESS_ZONE);
    }
}
