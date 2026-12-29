package com.prdmanage.module.performance;

import static com.prdmanage.module.system.permission.PermissionCatalog.*;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.performance.PerformanceMapper.PeopleFilter;
import com.prdmanage.module.system.SystemChecks;
import com.prdmanage.module.system.permission.PermissionService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;

public final class PerformanceEvaluationRules {

    public static final String ADJUSTMENT_MODULE = "PERFORMANCE_ADJUSTMENT";
    private static final SqlScope EVERYONE = new SqlScope("1=1", Map.of());
    private static final SqlScope NO_ONE = new SqlScope("1=0", Map.of());
    private static final BigDecimal DAILY_DEDUCTION = new BigDecimal("0.5");
    static final String TASK_OVERDUE = "overdue_days>0";

    private PerformanceEvaluationRules() {
    }

    public record AssessmentPeriod(String month, LocalDate monthStart, LocalDate monthEnd, LocalDate statEndDate) {

        public static AssessmentPeriod of(String value, LocalDate today) {
            return of(value, today, "month");
        }

        public static AssessmentPeriod of(String value, LocalDate today, String errorField) {
            YearMonth month = value == null ? YearMonth.from(today) : parseMonth(value, errorField);
            return forMonth(month, today);
        }

        static AssessmentPeriod forMonth(YearMonth month, LocalDate today) {
            LocalDate end = month.atEndOfMonth();
            return new AssessmentPeriod(month.toString(), month.atDay(1), end, today.isBefore(end) ? today : end);
        }

        public String compactMonth() {
            return month.replace("-", "");
        }

        public boolean started() {
            return !statEndDate.isBefore(monthStart);
        }

        LocalDateTime taskCreationLimitUtc() {
            return LocalDateTime.ofInstant(statEndDate.plusDays(1).atStartOfDay(BusinessClock.BUSINESS_ZONE).toInstant(),
                    ZoneOffset.UTC);
        }

        static YearMonth parseTaskMonth(String value) {
            String message = "请提供 YYYY-MM 格式的考核月份";
            if (value == null || !value.matches("[1-9][0-9]{3}-[0-9]{2}")) {
                throw SystemChecks.field("assessmentMonth", message);
            }
            return parseIsoMonth(value, "assessmentMonth", message);
        }

        private static YearMonth parseMonth(String value, String errorField) {
            String message = "考核月份格式应为 YYYY-MM 或 yyyyMM";
            if (!value.matches("[1-9][0-9]{3}-?[0-9]{2}")) {
                throw SystemChecks.field(errorField, message);
            }
            String normalized = value.length() == 6 ? value.substring(0, 4) + "-" + value.substring(4) : value;
            return parseIsoMonth(normalized, errorField, message);
        }

        private static YearMonth parseIsoMonth(String value, String errorField, String message) {
            try {
                return YearMonth.parse(value);
            } catch (DateTimeParseException failure) {
                throw SystemChecks.field(errorField, message);
            }
        }
    }

    static PeopleFilter assessmentPeople(PermissionService permissions, CurrentUser actor, String q,
                                         boolean includeInactive, boolean includeDeparted, Long userId) {
        return new PeopleFilter(SystemChecks.text(q), includeInactive, includeDeparted,
                peopleScope(permissions, actor, "PERFORMANCE", "u"), userId);
    }

    public static SqlScope peopleScope(PermissionService permissions, CurrentUser actor, String moduleCode,
                                       String personAlias) {
        return peopleScope(permissions, actor, moduleCode, personAlias, "performance");
    }

    public static SqlScope adjustmentPeopleScope(PermissionService permissions, CurrentUser actor, String personAlias) {
        var reviews = peopleScope(permissions, actor, "PERFORMANCE", personAlias);
        var adjustments = peopleScope(permissions, actor, ADJUSTMENT_MODULE, personAlias, "adjustment");
        var params = new java.util.HashMap<String,Object>(reviews.parameters());
        params.putAll(adjustments.parameters());
        return new SqlScope("(" + reviews.predicate() + ") AND (" + adjustments.predicate() + ")", params);
    }

    private static SqlScope peopleScope(PermissionService permissions, CurrentUser actor, String moduleCode,
                                        String personAlias, String prefix) {
        String scope = permissions.effectiveScope(actor, moduleCode);
        return switch (scope == null ? "" : scope) {
            case ALL -> EVERYONE;
            case SELF -> new SqlScope(personAlias + ".id=:" + prefix + "ActorId", Map.of(prefix + "ActorId", actor.id()));
            case DEPT_ONLY, DEPT_AND_SUB -> departmentScope(personAlias,
                    permissions.accessibleDepartmentIds(actor.id(), scope), prefix + "DepartmentIds");
            default -> NO_ONE;
        };
    }

    private static SqlScope departmentScope(String personAlias, List<Long> departments, String parameter) {
        return departments.isEmpty() ? NO_ONE : new SqlScope(personAlias + ".department_id IN (:" + parameter + ")",
                Map.of(parameter, departments));
    }

    public static String candidate(String issueAlias, String monthStartSql, String statEndDateSql) {
        return "%3$s >= %2$s AND %1$s.proposed_on <= %3$s".formatted(issueAlias, monthStartSql, statEndDateSql);
    }

    public static String pool(String issueAlias, String monthStartSql) {
        return "(%1$s.proposed_on >= %2$s OR %1$s.actual_completion_date IS NULL OR %1$s.actual_completion_date >= %2$s)"
                .formatted(issueAlias, monthStartSql);
    }

    public static String completed(String issueAlias, String statEndDateSql) {
        return "(%1$s.actual_completion_date IS NOT NULL AND %1$s.actual_completion_date <= %2$s)"
                .formatted(issueAlias, statEndDateSql);
    }

    public static String overdueDays(String issueAlias, String monthStartSql, String statEndDateSql) {
        return """
                CASE WHEN %1$s.expected_completion_date IS NULL THEN 0
                     ELSE GREATEST(DATEDIFF(IF(%4$s,%1$s.actual_completion_date,%3$s),
                                            GREATEST(%1$s.expected_completion_date,%2$s)),0) END
                """.formatted(issueAlias, monthStartSql, statEndDateSql, completed(issueAlias, statEndDateSql));
    }

    static String taskCandidate(String taskAlias) {
        return ":statEndDate>=:monthStart AND " + taskAlias + ".create_time<:taskCreationLimitUtc";
    }

    static String taskEligible(String taskAlias) {
        return """
                (%1$s.status IN ('NOT_STARTED','IN_PROGRESS','ON_HOLD')
                 OR (%1$s.status='COMPLETED' AND %1$s.actual_end_date IS NOT NULL))
                """.formatted(taskAlias);
    }

    static String taskEffectiveActualDate(String taskAlias) {
        return "CASE WHEN %1$s.status='COMPLETED' THEN %1$s.actual_end_date END".formatted(taskAlias);
    }

    static String taskPool(String effectiveActualDate) {
        return "(" + effectiveActualDate + " IS NULL OR " + effectiveActualDate + ">=:monthStart)";
    }

    static String taskCompleted(String effectiveActualDate) {
        return "(" + effectiveActualDate + " IS NOT NULL AND " + effectiveActualDate + "<=:statEndDate)";
    }

    static String taskOverdueDays(String effectiveActualDate, String plannedDate) {
        return """
                CASE WHEN %2$s IS NULL THEN 0 ELSE GREATEST(
                    DATEDIFF(LEAST(COALESCE(%1$s,:statEndDate),:statEndDate),
                             GREATEST(%2$s,DATE_SUB(:monthStart,INTERVAL 1 DAY))),0) END
                """.formatted(effectiveActualDate, plannedDate);
    }

    public enum TaskMetric {
        TOTAL("1=1"),
        COMPLETED("completed"),
        OVERDUE_COMPLETED("completed AND " + TASK_OVERDUE),
        INCOMPLETE("NOT completed"),
        OVERDUE_INCOMPLETE("NOT completed AND " + TASK_OVERDUE);

        final String predicate;

        TaskMetric(String predicate) {
            this.predicate = predicate;
        }

        static TaskMetric parse(String value) {
            if (value != null) {
                for (var metric : values()) {
                    if (metric.name().equals(value)) return metric;
                }
            }
            throw SystemChecks.field("assessmentMetric", "请提供有效的研发任务考核指标");
        }
    }

    static BigDecimal deduction(long overdueDays) {
        return DAILY_DEDUCTION.multiply(BigDecimal.valueOf(overdueDays));
    }

    public static BigDecimal signedDeduction(long overdueDays) {
        return deduction(overdueDays).negate();
    }
}
