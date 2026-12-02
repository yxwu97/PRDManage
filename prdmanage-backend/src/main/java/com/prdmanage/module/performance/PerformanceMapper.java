package com.prdmanage.module.performance;

import static com.prdmanage.module.performance.PerformanceTypes.*;

import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.system.SystemChecks;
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
    private static final String PERSON_FIELDS = "u.id AS user_id,u.user_no,u.display_name,d.name AS department_name,u.status ";
    private static final String PERSON_ORDER = " ORDER BY u.display_name,u.id";
    private static final String EFFECTIVE_CLOSE_DATE = """
            CASE WHEN i.status='CLOSED' THEN
                CASE WHEN EXISTS (
                    SELECT 1 FROM t_operation_log hl
                    WHERE hl.target_type='ISSUE' AND hl.target_id=i.id AND hl.action='HISTORICAL_STATUS'
                      AND NOT EXISTS (SELECT 1 FROM t_issue_transition tr
                          WHERE tr.issue_id=i.id AND tr.to_status<>'CLOSED' AND tr.create_time>hl.create_time)
                ) THEN COALESCE(i.actual_completion_date,i.closed_on)
                ELSE COALESCE(i.closed_on,i.actual_completion_date,DATE(CONVERT_TZ(i.update_time,'+00:00','+08:00')))
                END
            END
            """;
    private static final String EVALUATION = """
            , work AS (
                SELECT p.user_id,i.id AS issue_id,i.issue_no,i.title,i.status,i.proposed_on,i.expected_completion_date,
                       %s AS effective_close_date
                FROM people p JOIN t_issue_participant owner ON owner.user_id=p.user_id AND owner.role='OWNER'
                JOIN t_issue i ON i.id=owner.issue_id
                WHERE i.proposed_on<=:monthEnd AND (%s)
            ), pool AS (
                SELECT work.*,proposed_on>=:monthStart AS applied,
                       COALESCE(effective_close_date<=:monthEnd,FALSE) AS completed
                FROM work WHERE proposed_on>=:monthStart OR effective_close_date IS NULL OR effective_close_date>=:monthStart
            ), evaluated AS (
                SELECT pool.*,
                       GREATEST(COALESCE(DATEDIFF(IF(completed,effective_close_date,:statEndDate),
                                                expected_completion_date),0),0) AS overdue_days
                FROM pool
            )
            """;
    private static final String ISSUE_FIELDS = """
            SELECT issue_id AS id,issue_no,title,status,proposed_on,expected_completion_date,effective_close_date,overdue_days
            FROM evaluated
            """;
    private static final String ISSUE_ORDER = " ORDER BY proposed_on DESC,issue_id DESC";
    private static final String TOTALS = """
            SELECT p.user_id,p.user_no,p.display_name,p.department_name,p.status,
                   %s AS applied_count,%s AS carried_over_count,%s AS total_count,
                   %s AS completed_count,%s AS overdue_completed_count,%s AS incomplete_count,
                   COALESCE(SUM(e.overdue_days),0) AS overdue_days
            FROM people p LEFT JOIN evaluated e ON e.user_id=p.user_id
            GROUP BY p.user_id,p.user_no,p.display_name,p.department_name,p.status
            ORDER BY p.display_name,p.user_id
            """.formatted(Metric.APPLIED.count(), Metric.CARRIED_OVER.count(), Metric.TOTAL.count(),
                    Metric.COMPLETED.count(), Metric.OVERDUE_COMPLETED.count(), Metric.INCOMPLETE.count());

    private final JdbcClient jdbc;

    PerformanceMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    int countPeople(PeopleFilter filter) {
        return jdbc.sql("SELECT COUNT(*) " + filter.where()).params(filter.parameters()).query(Integer.class).single();
    }

    Optional<Person> person(PeopleFilter filter) {
        return jdbc.sql("SELECT " + PERSON_FIELDS + filter.where()).params(filter.parameters())
                .query(Person.class).optional();
    }

    List<Aggregate> totals(PeopleFilter filter, Period period, SqlScope issueScope, long offset, int limit) {
        return totalsQuery(filter, period, issueScope, offset, limit).bind(jdbc).query(Aggregate.class).list();
    }

    static SqlQuery totalsQuery(PeopleFilter filter, Period period, SqlScope issueScope, long offset, int limit) {
        var parameters = filter.parameters();
        parameters.put("peopleOffset", offset);
        parameters.put("peopleLimit", limit);
        return evaluate(people(filter.where() + PERSON_ORDER + " LIMIT :peopleLimit OFFSET :peopleOffset"),
                TOTALS, period, issueScope, parameters);
    }

    int countIssues(long personId, Period period, SqlScope scope, Metric metric) {
        return forPerson(personId, period, scope, "SELECT COUNT(*) FROM evaluated WHERE " + metric.predicate)
                .query(Integer.class).single();
    }

    List<Issue> issues(long personId, Period period, SqlScope scope, Metric metric, SystemChecks.Page page) {
        return forPerson(personId, period, scope,
                ISSUE_FIELDS + " WHERE " + metric.predicate + ISSUE_ORDER + " LIMIT :issueLimit OFFSET :issueOffset")
                .param("issueLimit", page.size()).param("issueOffset", page.offset()).query(Issue.class).list();
    }

    List<Issue> penalties(long personId, Period period, SqlScope scope) {
        return forPerson(personId, period, scope, ISSUE_FIELDS + " WHERE overdue_days>0" + ISSUE_ORDER)
                .query(Issue.class).list();
    }

    private JdbcClient.StatementSpec forPerson(long personId, Period period, SqlScope scope, String sql) {
        return evaluate("WITH people AS (SELECT :personId AS user_id)", sql, period, scope, Map.of("personId", personId))
                .bind(jdbc);
    }

    private static SqlQuery evaluate(String people, String sql, Period period, SqlScope issueScope, Map<String, ?> input) {
        String evaluated = EVALUATION.formatted(EFFECTIVE_CLOSE_DATE, issueScope.predicate());
        var parameters = new HashMap<String, Object>(input);
        parameters.putAll(issueScope.parameters());
        parameters.put("monthStart", period.monthStart());
        parameters.put("monthEnd", period.monthEnd());
        parameters.put("statEndDate", period.statEndDate());
        return new SqlQuery(people + evaluated + sql, parameters);
    }

    private static String people(String where) {
        return "WITH people AS (SELECT " + PERSON_FIELDS + where + ")";
    }

    record SqlQuery(String sql, Map<String, Object> parameters) {
        JdbcClient.StatementSpec bind(JdbcClient jdbc) {
            return jdbc.sql(sql).params(parameters);
        }
    }

    record PeopleFilter(String q, boolean includeInactive, SqlScope scope, Long targetPerson) {
        String where() {
            String statuses = includeInactive ? " IN ('ACTIVE','DISABLED')" : "='ACTIVE'";
            String search = q == null ? "" : " AND (u.display_name LIKE :q ESCAPE '!' OR u.user_no LIKE :q ESCAPE '!')";
            String exact = targetPerson == null ? "" : " AND u.id=:targetPerson";
            return PEOPLE + "WHERE u.status" + statuses + " " + ENGINEER
                    + " AND (" + scope.predicate() + ")" + search + exact;
        }

        Map<String, Object> parameters() {
            var result = new HashMap<String, Object>(scope.parameters());
            if (q != null) result.put("q", SystemChecks.pattern(q));
            if (targetPerson != null) result.put("targetPerson", targetPerson);
            return result;
        }
    }

    record Aggregate(long userId, String userNo, String displayName, String departmentName, String status,
                     int appliedCount, int carriedOverCount, int totalCount, int completedCount,
                     int overdueCompletedCount, int incompleteCount, long overdueDays) {
        Person person() {
            return new Person(userId, userNo, displayName, departmentName, status);
        }

        Totals totals() {
            return new Totals(appliedCount, carriedOverCount, totalCount, completedCount, overdueCompletedCount,
                    incompleteCount, overdueDays);
        }
    }
}
