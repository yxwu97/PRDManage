package com.prdmanage.module.sequence;

public enum SequenceKey {
    RD_TASK_PACKAGE,
    RD_TASK,
    ISSUE,
    PRESALES_SUPPORT,
    CUSTOMER,
    OA_USER(5, 99_999),
    OA_HARDWARE(5, 99_999),
    OA_PROJECT(5, 99_999);

    private final int digits;
    private final long lastValue;

    SequenceKey() {
        this(6, Long.MAX_VALUE);
    }

    SequenceKey(int digits, long lastValue) {
        this.digits = digits;
        this.lastValue = lastValue;
    }

    int digits() {
        return digits;
    }

    boolean contains(long value) {
        return value > 0 && value <= lastValue;
    }
}
