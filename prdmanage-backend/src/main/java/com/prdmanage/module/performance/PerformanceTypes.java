package com.prdmanage.module.performance;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.prdmanage.module.system.SystemChecks;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;

final class PerformanceTypes {

    private PerformanceTypes() {
    }

    enum Metric {
        APPLIED("applied"),
        CARRIED_OVER("NOT applied"),
        TOTAL("TRUE"),
        COMPLETED("completed"),
        OVERDUE_COMPLETED("completed AND overdue_days > 0"),
        INCOMPLETE("NOT completed");

        final String predicate;

        Metric(String predicate) {
            this.predicate = predicate;
        }

        static Metric parse(String value) {
            try {
                return valueOf(value);
            } catch (IllegalArgumentException failure) {
                throw SystemChecks.field("metric", "请选择有效的考核指标");
            }
        }

        String count() {
            return "COUNT(CASE WHEN " + predicate + " THEN issue_id END)";
        }
    }

    record Period(String month, LocalDate monthStart, LocalDate monthEnd, LocalDate statEndDate) {
        static Period of(String value, LocalDate today) {
            YearMonth current = YearMonth.from(today);
            YearMonth month = value == null ? current : parseMonth(value);
            LocalDate end = month.atEndOfMonth();
            return new Period(month.toString(), month.atDay(1), end, current.equals(month) ? today : end);
        }

        private static YearMonth parseMonth(String value) {
            if (!value.matches("[1-9][0-9]{3}-[0-9]{2}")) {
                throw SystemChecks.field("month", "考核月份格式应为 YYYY-MM");
            }
            try {
                return YearMonth.parse(value);
            } catch (DateTimeParseException failure) {
                throw SystemChecks.field("month", "考核月份格式应为 YYYY-MM");
            }
        }
    }

    record Person(long userId, String userNo, String displayName, String departmentName, String status) {
    }

    record Totals(int appliedCount, int carriedOverCount, int totalCount, int completedCount,
                  int overdueCompletedCount, int incompleteCount, long overdueDays) {
    }

    record Row(@JsonUnwrapped Person person, int appliedCount, int carriedOverCount, int totalCount,
               int completedCount, int overdueCompletedCount, int incompleteCount, BigDecimal score) {
    }

    record MonthPage(String month, List<Row> items, int total, int pageNum, int pageSize) {
    }

    record Issue(long id, String issueNo, String title, String status, LocalDate proposedOn,
                 LocalDate expectedCompletionDate, LocalDate effectiveCloseDate, int overdueDays) {
    }

    record Penalty(@JsonUnwrapped Issue issue, BigDecimal deduction) {
    }

    record ScoreDetail(String month, LocalDate statEndDate, long userId, String displayName,
                       @JsonUnwrapped PerformanceScorer.Score calculation, List<Penalty> penalties) {
    }
}
