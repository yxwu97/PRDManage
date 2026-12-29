package com.prdmanage.common;

import java.time.*;
import java.util.concurrent.atomic.AtomicReference;

public final class MutableBusinessClock extends Clock {
    private final AtomicReference<Instant> now;
    private final ZoneId zone;
    public MutableBusinessClock(Instant initial) { this(new AtomicReference<>(initial), ZoneOffset.UTC); }
    private MutableBusinessClock(AtomicReference<Instant> now, ZoneId zone) { this.now=now; this.zone=zone; }
    public void set(Instant time) { now.set(time); }
    @Override public Instant instant() { return now.get(); }
    @Override public ZoneId getZone() { return zone; }
    @Override public Clock withZone(ZoneId zone) { return new MutableBusinessClock(now,zone); }
    public BusinessClock businessClock() { return new BusinessClock(this); }
}
