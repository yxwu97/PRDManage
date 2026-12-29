package com.prdmanage.module.performance.review;

import com.prdmanage.common.BusinessClock;
import java.time.*;
import org.springframework.stereotype.Component;

@Component
public record ReviewTypes(BusinessClock clock) {
    public enum Visibility { FULL, LIMITED }
    public enum Pending { MISSING_ROLE, MISSING_DATE, UNKNOWN_COVERAGE, UNCONFIRMED, CONFLICT }
    public LocalDate month(String value) {
        try {
            if (value != null && value.matches("[1-9][0-9]{3}-[0-9]{2}")) return YearMonth.parse(value).atDay(1);
        } catch (DateTimeException ignored) { }
        throw ReviewErrors.invalid("考核月份须为 YYYY-MM");
    }
    public LocalDate current() { return clock.businessDate().withDayOfMonth(1); }
    public LocalDate cutoff(LocalDate m) {
        LocalDate end = m.plusMonths(1).minusDays(1);
        return end.isBefore(clock.businessDate()) ? end : clock.businessDate();
    }
    public static String version(long v) { return Long.toString(v); }
}
