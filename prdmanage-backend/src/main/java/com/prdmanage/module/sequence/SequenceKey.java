package com.prdmanage.module.sequence;

import java.util.Locale;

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

    static String yearlyRdProject(int year) {
        return "RD_PROJECT_" + year;
    }

    static String format(String prefix, int digits, long value) {
        return prefix + String.format(Locale.ROOT, "%0" + digits + "d", value);
    }
}
