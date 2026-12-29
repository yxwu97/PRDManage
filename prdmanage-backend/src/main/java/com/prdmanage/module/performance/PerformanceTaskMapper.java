package com.prdmanage.module.performance;

import com.prdmanage.module.performance.review.LegacyReviewReader;

import static com.prdmanage.module.performance.PerformanceEvaluationRules.*;
import static com.prdmanage.module.performance.PerformanceEvaluationRules.TaskMetric.*;

import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.performance.PerformanceMapper.SqlQuery;
import com.prdmanage.module.performance.PerformanceTypes.Person;
import com.prdmanage.module.rd.RdQueries;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class PerformanceTaskMapper {

    private static final String EVALUATED = """
            SELECT user_id,task_id,planned_end_date,effective_actual_date,%s AS completed,%s AS overdue_days
            FROM (
                SELECT p.user_id,t.id AS task_id,t.planned_end_date,%s AS effective_actual_date
                FROM %s p JOIN t_rd_task_participant owner ON owner.user_id=p.user_id AND owner.role='OWNER'
                JOIN t_rd_task t ON t.id=owner.task_id
                WHERE %s AND %s AND (%s)
            ) work WHERE %s
            """;

    private static final String PERSON = "(SELECT :taskOwner AS user_id)";

    private static final String TOTALS = """
            , task_totals AS (
                SELECT user_id,COUNT(CASE WHEN %s THEN 1 END) AS total_count,
                       COUNT(CASE WHEN %s THEN 1 END) AS completed_count,
                       COUNT(CASE WHEN %s THEN 1 END) AS overdue_completed_count,
                       COUNT(CASE WHEN %s THEN 1 END) AS incomplete_count,
                       COUNT(CASE WHEN %s THEN 1 END) AS overdue_incomplete_count,
                       SUM(overdue_days) AS overdue_days
                FROM evaluated GROUP BY user_id
            ), adjustments AS (
                SELECT a.user_id,SUM(a.adjustment_score) AS adjustment_score
                FROM people p JOIN t_performance_adjustment a ON a.user_id=p.user_id
                WHERE a.assessment_month=:compactMonth AND %s
                GROUP BY a.user_id
            )
            SELECT p.user_id,p.user_no,p.display_name,p.department_name,p.status,p.employment_status,
                   COALESCE(t.total_count,0) AS total_count,COALESCE(t.completed_count,0) AS completed_count,
                   COALESCE(t.overdue_completed_count,0) AS overdue_completed_count,
                   COALESCE(t.incomplete_count,0) AS incomplete_count,
                   COALESCE(t.overdue_incomplete_count,0) AS overdue_incomplete_count,
                   COALESCE(t.overdue_days,0) AS overdue_days,COALESCE(a.adjustment_score,0.0) AS adjustment_score
            FROM people p LEFT JOIN task_totals t ON t.user_id=p.user_id
            LEFT JOIN adjustments a ON a.user_id=p.user_id
            ORDER BY p.display_name,p.user_id
            """.formatted(TOTAL.predicate, COMPLETED.predicate, OVERDUE_COMPLETED.predicate,
                INCOMPLETE.predicate, OVERDUE_INCOMPLETE.predicate,
                PerformanceTypes.AdjustmentDimension.TASK.predicate);

    private static final String PENALTIES = """
            SELECT e.task_id,t.task_no,t.name,t.status,tree.archived,e.completed,
                   e.planned_end_date,e.effective_actual_date AS actual_end_date,e.overdue_days
            FROM (%s) e JOIN t_rd_task t ON t.id=e.task_id JOIN project_tree tree ON tree.id=t.project_id
            WHERE %s
            ORDER BY e.overdue_days DESC,t.task_no,t.id
            """;

    private final LegacyReviewReader jdbc;

    PerformanceTaskMapper(LegacyReviewReader jdbc) {
        this.jdbc = jdbc;
    }

    List<TaskAggregate> totals(SqlQuery people, AssessmentPeriod period, SqlScope taskScope) {
        var parameters = parameters(period, taskScope);
        parameters.putAll(people.parameters());
        parameters.put("compactMonth", period.compactMonth());
        var evaluated = ", evaluated AS (" + evaluated("people", taskScope) + ")";
        return jdbc.sql(PerformanceMapper.peopleCte(people) + evaluated + TOTALS).params(parameters)
                .query(TaskAggregate.class).list();
    }

    static SqlScope selection(long personId, AssessmentPeriod period, SqlScope taskScope, TaskMetric metric) {
        var parameters = parameters(period, taskScope);
        parameters.put("taskOwner", personId);
        return new SqlScope("t.id IN (SELECT task_id FROM (" + evaluated(PERSON, taskScope)
                + ") evaluated WHERE " + metric.predicate + ")", parameters);
    }

    List<TaskPenaltyRow> penalties(long personId, AssessmentPeriod period, SqlScope taskScope) {
        var parameters = parameters(period, taskScope);
        parameters.put("taskOwner", personId);
        return jdbc.sql(RdQueries.PROJECT_TREE + PENALTIES.formatted(evaluated(PERSON, taskScope), TASK_OVERDUE))
                .params(parameters).query(TaskPenaltyRow.class).list();
    }

    record ArchivedTask(String taskId, String taskCode, String title, String status,
                        LocalDate plannedOn, LocalDate completedOn, int overdueDays) {}

    com.prdmanage.common.PageResult<ArchivedTask> archived(long personId, AssessmentPeriod period,
            SqlScope scope, TaskMetric metric, com.prdmanage.module.system.SystemChecks.Page page) {
        var args = parameters(period,scope);
        args.put("taskOwner",personId);
        String source = " FROM (" + evaluated(PERSON,scope) + ") e JOIN t_rd_task t ON t.id=e.task_id WHERE "
                + metric.predicate;
        int total = jdbc.sql("SELECT COUNT(*)" + source).params(args).query(Integer.class).single();
        var rows = jdbc.sql("""
                SELECT CAST(t.id AS CHAR) task_id,t.task_no task_code,t.name title,t.status,
                       e.planned_end_date planned_on,e.effective_actual_date completed_on,e.overdue_days
                """ + source + " ORDER BY t.task_no,t.id LIMIT :maxRows OFFSET :startRow")
                .params(args).param("maxRows",page.size()).param("startRow",page.offset())
                .query(ArchivedTask.class).list();
        return new com.prdmanage.common.PageResult<>(rows,total,page.number(),page.size());
    }

    private static String evaluated(String people, SqlScope taskScope) {
        String actual = "effective_actual_date";
        return EVALUATED.formatted(taskCompleted(actual), taskOverdueDays(actual, "planned_end_date"),
                taskEffectiveActualDate("t"), people, taskEligible("t"), taskCandidate("t"),
                taskScope.predicate(), taskPool(actual));
    }

    private static Map<String, Object> parameters(AssessmentPeriod period, SqlScope taskScope) {
        var parameters = new HashMap<String, Object>(taskScope.parameters());
        parameters.put("monthStart", period.monthStart());
        parameters.put("statEndDate", period.statEndDate());
        parameters.put("taskCreationLimitUtc", period.taskCreationLimitUtc());
        return parameters;
    }

    record TaskPenaltyRow(long taskId, String taskNo, String name, String status, boolean archived, boolean completed,
                          LocalDate plannedEndDate, LocalDate actualEndDate, int overdueDays) {}

    record TaskAggregate(long userId, String userNo, String displayName, String departmentName, String status,
                         String employmentStatus, int totalCount, int completedCount, int overdueCompletedCount,
                         int incompleteCount, int overdueIncompleteCount, long overdueDays, BigDecimal adjustmentScore) {
        Person person() {
            return new Person(userId, userNo, displayName, departmentName, status, employmentStatus);
        }
    }
}
