package com.prdmanage.module.performance.review;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

final class ReviewOverdueRules {
    private ReviewOverdueRules() {}

    static int days(LocalDate planned, LocalDate completed, LocalDate cutoff) {
        LocalDate end = completed == null || completed.isAfter(cutoff) ? cutoff : completed;
        LocalDate from = cutoff.withDayOfMonth(1);
        if (planned.isBefore(from)) return (int) ChronoUnit.DAYS.between(from, end) + 1;
        return (int) Math.max(0, ChronoUnit.DAYS.between(planned, end));
    }
}
