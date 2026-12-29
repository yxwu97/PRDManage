package com.prdmanage.module.performance;

import com.prdmanage.module.performance.review.LegacyReviewReader;

import static com.prdmanage.module.performance.PerformanceTypes.*;

import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.performance.PerformanceEvaluationRules.AssessmentPeriod;
import com.prdmanage.module.system.SystemChecks;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class PerformanceMapper {

    private static final String PEOPLE = """
            FROM t_user u JOIN t_department d ON d.id=u.department_id
            """;
    private static final String ENGINEER = """
            AND EXISTS (
                SELECT 1 FROM t_role r WHERE r.role_code='RD_ENGINEER' AND r.status='ACTIVE'
                  AND (EXISTS (SELECT 1 FROM t_user_role ur WHERE ur.user_id=u.id AND ur.role_id=r.id)
                    OR EXISTS (SELECT 1 FROM t_department_role dr
                               WHERE dr.department_id=u.department_id AND dr.role_id=r.id))
            )
            """;
    private static final String PERSON_FIELDS = """
            u.id AS user_id,u.user_no,u.display_name,d.name AS department_name,u.status,u.employment_status
            """;
    private static final String PERSON_ORDER = " ORDER BY u.display_name,u.id";
    private static final String EVALUATION = """
            , work AS (
                SELECT p.user_id,i.id AS issue_id,i.issue_no,i.title,i.status,i.proposed_on,i.expected_completion_date,
                       i.actual_completion_date
                FROM people p JOIN t_issue_participant owner ON owner.user_id=p.user_id AND owner.role='OWNER'
                JOIN t_issue i ON i.id=owner.issue_id
                WHERE %s AND (%s)
            ), pool AS (
                SELECT work.*,proposed_on>=:monthStart AS applied,%s AS completed
                FROM work WHERE %s
            ), evaluated AS (
                SELECT pool.*,%s AS overdue_days FROM pool
            )
            """;
    private static final String ISSUE_FIELDS = """
            SELECT issue_id AS id,issue_no,title,status,proposed_on,expected_completion_date,actual_completion_date,
                   overdue_days,completed
            FROM evaluated
            """;
    private static final String ISSUE_ORDER = " ORDER BY proposed_on DESC,issue_id DESC";
    private static final String PENALTIES = """
            SELECT evaluated.*,a.id AS adjustment_id,a.adjustment_score
            FROM evaluated LEFT JOIN t_performance_adjustment a
              ON a.assessment_month=:compactMonth AND a.module_type='ISSUE' AND a.user_id=:personId
                 AND a.business_key=evaluated.issue_id
            WHERE overdue_days>0
            """;
    private static final String TOTALS = """
            SELECT p.user_id,p.user_no,p.display_name,p.department_name,p.status,p.employment_status,
                   %s AS applied_count,%s AS carried_over_count,%s AS total_count,
                   %s AS completed_count,%s AS overdue_completed_count,%s AS incomplete_count,
                   %s AS overdue_incomplete_count,COALESCE(SUM(e.overdue_days),0) AS overdue_days,
                   COALESCE(a.adjustment_score,0.0) AS adjustment_score,COALESCE(a.adjustment_count,0) AS adjustment_count
            FROM people p LEFT JOIN evaluated e ON e.user_id=p.user_id
            LEFT JOIN (
                SELECT a.user_id,SUM(a.adjustment_score) AS adjustment_score,COUNT(*) AS adjustment_count
                FROM people p JOIN t_performance_adjustment a ON a.user_id=p.user_id
                WHERE a.assessment_month=:compactMonth AND %s GROUP BY a.user_id
            ) a ON a.user_id=p.user_id
            GROUP BY p.user_id,p.user_no,p.display_name,p.department_name,p.status,p.employment_status,
                     a.adjustment_score,a.adjustment_count
            ORDER BY p.display_name,p.user_id
            """.formatted(Metric.APPLIED.count(), Metric.CARRIED_OVER.count(), Metric.TOTAL.count(),
                    Metric.COMPLETED.count(), Metric.OVERDUE_COMPLETED.count(), Metric.INCOMPLETE.count(),
                    Metric.OVERDUE_INCOMPLETE.count(), AdjustmentDimension.ISSUE.predicate);
    private static final String ADJUSTMENT_FILTER = """
            WHERE a.user_id=:personId AND a.assessment_month=:compactMonth AND %s
            """;
    private static final String ADJUSTMENT_TOTALS = """
            SELECT COALESCE(SUM(a.adjustment_score),0.0) AS adjustment_score,COUNT(*) AS adjustment_count
            FROM t_performance_adjustment a
            """ + ADJUSTMENT_FILTER;
    private static final String SCORE_ADJUSTMENTS = """
            SELECT a.id,a.assessment_month,a.module_type,a.business_id,
                   COALESCE(i.issue_no,s.support_no,r.project_no) AS business_no,
                   COALESCE(i.title,s.title,r.name) AS business_name,FALSE AS business_readable,
                   a.adjustment_score,a.description,a.adjusted_by,u.display_name AS adjusted_by_name,a.adjusted_on
            FROM t_performance_adjustment a
            JOIN t_user u ON u.id=a.adjusted_by
            LEFT JOIN t_issue i ON a.module_type='ISSUE' AND i.id=a.business_id
            LEFT JOIN t_presales_support s ON a.module_type='PRESALES_SUPPORT' AND s.id=a.business_id AND s.workflow_type='SER01'
            LEFT JOIN t_rd_project r ON a.module_type='RD_PROJECT' AND r.id=a.business_id
            """ + ADJUSTMENT_FILTER + """
            ORDER BY a.adjusted_on DESC,a.id DESC
            """;

    private final LegacyReviewReader jdbc;

    PerformanceMapper(LegacyReviewReader jdbc) {
        this.jdbc = jdbc;
    }

    int countPeople(PeopleFilter filter) {
        return jdbc.sql("SELECT COUNT(*) " + filter.where()).params(filter.parameters()).query(Integer.class).single();
    }

    Optional<Person> person(PeopleFilter filter) {
        return jdbc.sql("SELECT " + PERSON_FIELDS + filter.where()).params(filter.parameters())
                .query(Person.class).optional();
    }

    List<Person> people(SqlQuery selection) {
        return selection.bind(jdbc).query(Person.class).list();
    }

    static SqlQuery pageOfPeople(PeopleFilter filter, long offset, int limit) {
        var parameters = filter.parameters();
        parameters.put("peopleOffset", offset);
        parameters.put("peopleLimit", limit);
        return new SqlQuery("SELECT " + PERSON_FIELDS + filter.where() + PERSON_ORDER
                + " LIMIT :peopleLimit OFFSET :peopleOffset", parameters);
    }

    static SqlQuery selectedPeople(PeopleFilter filter, List<Long> ids) {
        var parameters = filter.parameters();
        parameters.put("selectedPeopleIds", ids);
        return new SqlQuery("SELECT " + PERSON_FIELDS + filter.where() + " AND u.id IN (:selectedPeopleIds)", parameters);
    }

    List<Aggregate> totals(SqlQuery people, AssessmentPeriod period, SqlScope issueScope) {
        return totalsQuery(people, period, issueScope).bind(jdbc).query(Aggregate.class).list();
    }

    static SqlQuery totalsQuery(SqlQuery people, AssessmentPeriod period, SqlScope issueScope) {
        var parameters = new HashMap<>(people.parameters());
        parameters.put("compactMonth", period.compactMonth());
        return evaluate(peopleCte(people), TOTALS, period, issueScope, parameters);
    }

    int countIssues(long personId, AssessmentPeriod period, SqlScope scope, Metric metric) {
        return forPerson(personId, period, scope, "SELECT COUNT(*) FROM evaluated WHERE " + metric.predicate)
                .query(Integer.class).single();
    }

    List<Issue> issues(long personId, AssessmentPeriod period, SqlScope scope, Metric metric, SystemChecks.Page page) {
        return forPerson(personId, period, scope,
                ISSUE_FIELDS + " WHERE " + metric.predicate + ISSUE_ORDER + " LIMIT :issueLimit OFFSET :issueOffset")
                .param("issueLimit", page.size()).param("issueOffset", page.offset()).query(Issue.class).list();
    }

    List<PenaltyRow> penalties(long personId, AssessmentPeriod period, SqlScope scope) {
        return forPerson(personId, period, scope, PENALTIES + ISSUE_ORDER).param("compactMonth", period.compactMonth())
                .query(PenaltyRow.class).list();
    }

    boolean personInScope(long personId, SqlScope scope) {
        return jdbc.sql("SELECT EXISTS(SELECT 1 FROM t_user u WHERE u.id=:personId AND (" + scope.predicate() + "))")
                .param("personId", personId).params(scope.parameters()).query(Boolean.class).single();
    }

    AdjustmentTotals adjustmentTotals(long personId, String compactMonth, AdjustmentDimension dimension) {
        return adjustmentsForPerson(ADJUSTMENT_TOTALS, personId, compactMonth, dimension)
                .query(AdjustmentTotals.class).single();
    }

    List<ScoreAdjustment> scoreAdjustments(long personId, String compactMonth, AdjustmentDimension dimension) {
        return adjustmentsForPerson(SCORE_ADJUSTMENTS, personId, compactMonth, dimension)
                .query(ScoreAdjustment.class).list();
    }

    private JdbcClient.StatementSpec adjustmentsForPerson(String sql, long personId, String compactMonth,
                                                          AdjustmentDimension dimension) {
        return jdbc.sql(sql.formatted(dimension.predicate)).param("personId", personId).param("compactMonth", compactMonth);
    }

    private JdbcClient.StatementSpec forPerson(long personId, AssessmentPeriod period, SqlScope scope, String sql) {
        return evaluate("WITH people AS (SELECT :personId AS user_id)", sql, period, scope, Map.of("personId", personId))
                .bind(jdbc);
    }

    private static SqlQuery evaluate(String people, String sql, AssessmentPeriod period, SqlScope issueScope,
                                     Map<String, ?> input) {
        String evaluated = EVALUATION.formatted(
                PerformanceEvaluationRules.candidate("i", ":monthStart", ":statEndDate"), issueScope.predicate(),
                PerformanceEvaluationRules.completed("work", ":statEndDate"),
                PerformanceEvaluationRules.pool("work", ":monthStart"),
                PerformanceEvaluationRules.overdueDays("pool", ":monthStart", ":statEndDate"));
        var parameters = new HashMap<String, Object>(input);
        parameters.putAll(issueScope.parameters());
        parameters.put("monthStart", period.monthStart());
        parameters.put("statEndDate", period.statEndDate());
        return new SqlQuery(people + evaluated + sql, parameters);
    }

    static String peopleCte(SqlQuery selection) {
        return "WITH people AS (" + selection.sql() + ")";
    }

    record SqlQuery(String sql, Map<String, Object> parameters) {
        JdbcClient.StatementSpec bind(LegacyReviewReader jdbc) {
            return jdbc.sql(sql).params(parameters);
        }
    }

    record PenaltyRow(long issueId, String issueNo, String title, String status, LocalDate proposedOn,
                      LocalDate expectedCompletionDate, LocalDate actualCompletionDate,
                      int overdueDays, boolean completed, BigDecimal adjustmentScore, Long adjustmentId) {
        Issue issue() {
            return new Issue(issueId, issueNo, title, status, proposedOn, expectedCompletionDate, actualCompletionDate,
                    overdueDays, completed);
        }
    }

    record AdjustmentTotals(BigDecimal adjustmentScore, int adjustmentCount) {
    }

    record PeopleFilter(String q, boolean includeInactive, boolean includeDeparted, SqlScope scope, Long targetPerson) {
        PeopleFilter historical(LegacyReviewReader reader, com.prdmanage.common.CurrentUser actor) {
            return new PeopleFilter(q,includeInactive,includeDeparted,
                    reader.intersect(actor,"PERFORMANCE","t_user","u",scope),targetPerson);
        }

        String where() {
            String statuses = includeInactive ? " IN ('ACTIVE','DISABLED')" : "='ACTIVE'";
            String employment = includeDeparted ? "" : " AND u.employment_status <> 'LEFT'";
            String search = q == null ? "" : " AND (u.display_name LIKE :q ESCAPE '!' OR u.user_no LIKE :q ESCAPE '!')";
            String exact = targetPerson == null ? "" : " AND u.id=:targetPerson";
            return PEOPLE + "WHERE u.status" + statuses + " " + ENGINEER
                    + " AND (" + scope.predicate() + ")" + employment + search + exact;
        }

        Map<String, Object> parameters() {
            var result = new HashMap<String, Object>(scope.parameters());
            if (q != null) result.put("q", SystemChecks.pattern(q));
            if (targetPerson != null) result.put("targetPerson", targetPerson);
            return result;
        }
    }

    record Aggregate(long userId, String userNo, String displayName, String departmentName, String status,
                     String employmentStatus,
                     int appliedCount, int carriedOverCount, int totalCount, int completedCount,
                     int overdueCompletedCount, int incompleteCount, int overdueIncompleteCount, long overdueDays,
                     BigDecimal adjustmentScore, int adjustmentCount) {
        Person person() {
            return new Person(userId, userNo, displayName, departmentName, status, employmentStatus);
        }

        Totals totals() {
            return new Totals(appliedCount, carriedOverCount, totalCount, completedCount, overdueCompletedCount,
                    incompleteCount, overdueIncompleteCount, overdueDays);
        }
    }
}
