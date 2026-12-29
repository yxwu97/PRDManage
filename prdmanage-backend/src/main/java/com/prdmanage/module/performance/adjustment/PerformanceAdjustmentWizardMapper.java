package com.prdmanage.module.performance.adjustment;

import com.prdmanage.module.performance.review.LegacyReviewReader;

import static com.prdmanage.module.performance.PerformanceEvaluationRules.*;
import static com.prdmanage.module.performance.adjustment.PerformanceAdjustmentTypes.*;

import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.performance.PerformanceEvaluationRules.AssessmentPeriod;
import com.prdmanage.module.system.SystemChecks;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class PerformanceAdjustmentWizardMapper {

    private static final String TOTALS = "SELECT COALESCE(SUM(adjustment_score),0.0) AS score,COUNT(*) AS total_count "
            + "FROM t_performance_adjustment ";
    private static final String START = ":monthStart";
    private static final String END = ":statEndDate";
    private static final String ISSUE_POOL = candidate("target", START, END) + " AND " + pool("target", START);
    private static final String TICKET_OVERDUE = overdueDays("target", START, END);
    private static final String ISSUE_OWNER = ticketOwner("t_issue_participant", "issue_id");
    private static final String SUPPORT_OWNER = ticketOwner("t_presales_support_participant", "support_id");
    private static final String PROJECT_MEMBER = """
            target.archived_at IS NULL AND (target.manager_id=:userId OR EXISTS (
                SELECT 1 FROM t_rd_project_member m
                WHERE m.project_id=target.id AND m.user_id=:userId))
            """;
    private static final String PROJECT_OVERDUE = """
            :statEndDate>=:monthStart AND (target.start_date IS NULL OR target.start_date<=:statEndDate)
            AND COALESCE(target.actual_end_date,:statEndDate)>=:monthStart
            AND LEAST(COALESCE(target.actual_end_date,:statEndDate),:statEndDate)>target.planned_end_date
            """;
    private static final String CANDIDATE_FIELDS = """
            SELECT target.id AS business_id,target.%s AS business_no,target.%s AS business_name,
                   target.status,%s, %s AS overdue_days
            """;
    private static final String TICKET_DATES = """
            target.proposed_on,target.required_completion_date,target.expected_completion_date,
            target.actual_completion_date,NULL AS manager_id
            """;
    private static final String SUPPORT_SOURCE =
            "EXISTS (SELECT 1 FROM t_presales_oa_source oa WHERE oa.support_id=target.id AND oa.workflow_type=target.workflow_type)";
    private static final String SUPPORT_DATES = """
            target.proposed_on,target.required_completion_date,
            IF(%s,target.expected_completion_date,NULL) AS expected_completion_date,
            target.actual_completion_date,NULL AS manager_id
            """.formatted(SUPPORT_SOURCE);
    private static final String PROJECT_DATES = """
            target.start_date AS proposed_on,NULL AS required_completion_date,
            target.planned_end_date AS expected_completion_date,target.actual_end_date AS actual_completion_date,
            target.manager_id
            """;
    private static final String CANDIDATE_PAGE = """
            WITH candidate_page AS (
                %s ORDER BY proposed_on DESC,business_id DESC LIMIT :size OFFSET :offset
            )
            SELECT page.*,history.score AS historical_score,history.total_count AS historical_count,
                   COALESCE(monthly.adjustment_score,0.0) AS current_score,monthly.id AS current_id
            FROM candidate_page page
            JOIN LATERAL (
                %s WHERE module_type=:module AND business_id=page.business_id
            ) history ON TRUE
            LEFT JOIN t_performance_adjustment monthly
              ON monthly.assessment_month=:month AND monthly.module_type=:module AND monthly.user_id=:userId
                 AND monthly.business_key=page.business_id
            ORDER BY page.proposed_on DESC,page.business_id DESC
            """;

    private final JdbcClient jdbc;
    private final PerformanceAdjustmentMapper adjustments;

    private final LegacyReviewReader history;

    PerformanceAdjustmentWizardMapper(JdbcClient jdbc, PerformanceAdjustmentMapper adjustments, LegacyReviewReader history) {
        this.history=history;
        this.jdbc = jdbc;
        this.adjustments = adjustments;
    }

    AdjustmentTotals userMonth(String month, long userId) {
        return history.sql(TOTALS + "WHERE assessment_month=:month AND user_id=:userId")
                .param("month", month).param("userId", userId).query(AdjustmentTotals.class).single();
    }

    AdjustmentTotals businessTotals(ModuleType module, long businessId) {
        return history.sql(TOTALS + "WHERE module_type=:module AND business_id=:businessId")
                .param("module", module.name()).param("businessId", businessId).query(AdjustmentTotals.class).single();
    }

    PersonInfo person(long id) {
        return history.sql("SELECT display_name AS user_name,user_no FROM t_user WHERE id=:id")
                .param("id", id).query(PersonInfo.class).optional().orElseThrow(SystemChecks::notFound);
    }

    BusinessInfo business(ModuleType module, long id) {
        String sql = "SELECT %s AS business_no,%s AS business_name FROM %s WHERE id=:id"
                .formatted(module.numberColumn, module.nameColumn, module.table)
                + (module == ModuleType.PRESALES_SUPPORT ? " AND workflow_type='SER01'" : "");
        return history.sql(sql).param("id", id).query(BusinessInfo.class).optional().orElseThrow(SystemChecks::notFound);
    }

    BigDecimal issueDeduction(long businessId, long userId, AssessmentPeriod period) {
        String sql = "SELECT " + TICKET_OVERDUE + " FROM t_issue target WHERE target.id=:businessId AND "
                + ISSUE_OWNER + " AND " + ISSUE_POOL;
        long days = history.sql(sql).params(periodParams(period)).param("businessId", businessId)
                .param("userId", userId).query(Long.class).optional().orElse(0L);
        return signedDeduction(days);
    }

    PageResult<WizardCandidate> candidates(WizardQuery query, AssessmentPeriod period, SqlScope scope,
                                           SystemChecks.Page page) {
        var module = query.moduleType();
        String from = candidateFilter(module, query.category(), scope.predicate());
        var params = candidateParams(query, period, scope);
        int total = jdbc.sql("SELECT COUNT(*) " + from).params(params).query(Integer.class).single();
        if (page.offset() >= total) return new PageResult<>(List.of(), total, page.number(), page.size());
        var rows = jdbc.sql(CANDIDATE_PAGE.formatted(candidateFields(module) + from, TOTALS)).params(params)
                .param("size", page.size()).param("offset", page.offset()).query(CandidateRow.class).list();
        var ownerMap = adjustments.owners(module, rows.stream().map(CandidateRow::businessId).toList());
        var items = rows.stream().map(row -> row.withOwners(module, ownerMap.getOrDefault(row.businessId(), List.of())))
                .toList();
        return new PageResult<>(items, total, page.number(), page.size());
    }

    static String candidateFilter(ModuleType module, CandidateCategory category, String scope) {
        String related = switch (module) {
            case ISSUE -> ISSUE_OWNER;
            case PRESALES_SUPPORT -> SUPPORT_OWNER;
            case RD_PROJECT -> PROJECT_MEMBER;
            case OTHER -> throw new IllegalArgumentException("其他类无关联事项");
        };
        return " FROM %s target WHERE (%s) AND (%s) AND (%s)"
                .formatted(module.table, scope, related, categoryFilter(module, category))
                + (module == ModuleType.PRESALES_SUPPORT ? " AND target.workflow_type='SER01'" : "")
                + " AND (target.%s LIKE :q ESCAPE '!' OR UPPER(target.%s) LIKE UPPER(:q) ESCAPE '!')"
                .formatted(module.nameColumn, module.numberColumn);
    }

    private static String categoryFilter(ModuleType module, CandidateCategory category) {
        return switch (module) {
            case ISSUE -> ISSUE_POOL + " AND " + (category == CandidateCategory.COMPLETED
                    ? completed("target", END) : TICKET_OVERDUE + ">0");
            case PRESALES_SUPPORT -> switch (category) {
                case OVERDUE -> ISSUE_POOL + " AND " + SUPPORT_SOURCE + " AND " + TICKET_OVERDUE + ">0";
                case COMPLETED -> "target.actual_completion_date BETWEEN :monthStart AND :statEndDate";
                case ALL -> "TRUE";
            };
            case RD_PROJECT -> switch (category) {
                case OVERDUE -> PROJECT_OVERDUE;
                case COMPLETED -> "target.actual_end_date BETWEEN :monthStart AND :statEndDate";
                case ALL -> "TRUE";
            };
            case OTHER -> throw new IllegalArgumentException("其他类无关联事项");
        };
    }

    private static String candidateFields(ModuleType module) {
        String dates = switch (module) {
            case RD_PROJECT -> PROJECT_DATES;
            case PRESALES_SUPPORT -> SUPPORT_DATES;
            default -> TICKET_DATES;
        };
        return CANDIDATE_FIELDS.formatted(module.numberColumn, module.nameColumn, dates,
                module == ModuleType.ISSUE ? TICKET_OVERDUE : "0");
    }

    private static Map<String, Object> candidateParams(WizardQuery query, AssessmentPeriod period, SqlScope scope) {
        var params = new HashMap<String, Object>(scope.parameters());
        params.putAll(periodParams(period));
        params.put("month", period.compactMonth());
        params.put("module", query.moduleType().name());
        params.put("userId", query.userId());
        params.put("q", SystemChecks.pattern(query.q()));
        return params;
    }

    private static Map<String, LocalDate> periodParams(AssessmentPeriod period) {
        return Map.of("monthStart", period.monthStart(), "statEndDate", period.statEndDate());
    }

    private static String ticketOwner(String table, String foreignKey) {
        return "EXISTS (SELECT 1 FROM %s owner WHERE owner.%s=target.id AND owner.role='OWNER' AND owner.user_id=:userId)"
                .formatted(table, foreignKey);
    }

    record AdjustmentTotals(BigDecimal score, int totalCount) {
    }

    record PersonInfo(String userName, String userNo) {
    }

    record BusinessInfo(String businessNo, String businessName) {
    }

    private record CandidateRow(long businessId, String businessNo, String businessName, String status,
                                LocalDate proposedOn, LocalDate requiredCompletionDate, LocalDate expectedCompletionDate,
                                LocalDate actualCompletionDate, Long managerId, long overdueDays, BigDecimal historicalScore,
                                int historicalCount, BigDecimal currentScore, Long currentId) {
        WizardCandidate withOwners(ModuleType module, List<OwnerCandidate> owners) {
            var names = owners.stream().filter(owner -> module != ModuleType.RD_PROJECT
                            || (managerId != null && owner.userId() == managerId))
                    .map(OwnerCandidate::displayName).toList();
            return new WizardCandidate(businessId, businessNo, businessName, names, proposedOn, status,
                    requiredCompletionDate, expectedCompletionDate, actualCompletionDate, signedDeduction(overdueDays),
                    historicalScore, historicalCount, currentScore, currentId);
        }
    }
}
