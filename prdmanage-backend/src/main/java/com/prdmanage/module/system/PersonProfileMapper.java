package com.prdmanage.module.system;

import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.rd.RdQueries;
import com.prdmanage.module.system.SystemDtos.WorkStats;
import java.time.LocalDate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class PersonProfileMapper {

    private static final String COUNTS = """
            SELECT COUNT(CASE WHEN status='IN_PROGRESS' THEN 1 END) AS in_progress,
                   COUNT(CASE WHEN overdue THEN 1 END) AS overdue,
                   COUNT(CASE WHEN overdue AND DATEDIFF(:businessDate,due_date)>:superOverdueDays
                         THEN 1 END) AS super_overdue,
                   COUNT(CASE WHEN completed_on BETWEEN :monthStart AND :businessDate THEN 1 END) AS month_completed,
                   COUNT(CASE WHEN completed_on BETWEEN :yearStart AND :businessDate THEN 1 END) AS year_completed
            FROM (
            """;
    private final JdbcClient jdbc;

    PersonProfileMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Person person(long id) {
        return jdbc.sql("""
                SELECT u.user_no,u.display_name,d.name AS department_name,u.job_title,u.phone,u.email,u.status,
                       u.employment_status
                FROM t_user u JOIN t_department d ON d.id=u.department_id WHERE u.id=:personId
                """).param("personId", id).query(Person.class).optional().orElseThrow(SystemChecks::notFound);
    }

    WorkStats issues(long id, Dates dates, SqlScope scope) {
        return tickets(id, dates, scope, "t_issue", "i", "issue_id");
    }

    WorkStats presales(long id, Dates dates, SqlScope scope) {
        return tickets(id, dates, scope, "t_presales_support", "s", "support_id");
    }

    private WorkStats tickets(long id, Dates dates, SqlScope scope, String table, String alias, String foreignKey) {
        boolean support = table.equals("t_presales_support");
        String due = support ? "IF(ps_oa.support_id IS NULL,NULL,s.expected_completion_date)" : "i.expected_completion_date";
        String sql = COUNTS + """
                SELECT %1$s.status,%5$s AS due_date,
                       (%1$s.status<>'CLOSED' AND %5$s<:businessDate) AS overdue,
                       CASE WHEN %1$s.status IN ('RESOLVED','CLOSED')
                            THEN COALESCE(%1$s.actual_completion_date,%1$s.resolved_on,%1$s.closed_on) END AS completed_on
                FROM %2$s %1$s JOIN %2$s_participant owner
                    ON owner.%3$s=%1$s.id AND owner.role='OWNER' AND owner.user_id=:personId
                %6$s
                WHERE (%4$s)
                ) person_work
                """.formatted(alias, table, foreignKey, "(" + scope.predicate() + ")" +
                        (support ? " AND " + alias + ".workflow_type='SER01'" : ""),
                        due, support ? "LEFT JOIN t_presales_oa_source ps_oa ON ps_oa.support_id=s.id" : "");
        return bind(sql, id, dates).params(scope.parameters()).query(WorkStats.class).single();
    }

    WorkStats rdTasks(long id, Dates dates, SqlScope taskScope) {
        String sql = RdQueries.PROJECT_TREE + COUNTS + """
                SELECT t.status,t.planned_end_date AS due_date,
                       (t.status IN ('NOT_STARTED','IN_PROGRESS','ON_HOLD') AND t.planned_end_date<:businessDate) AS overdue,
                       CASE WHEN t.status='COMPLETED' THEN t.actual_end_date END AS completed_on
                FROM t_rd_task t JOIN t_rd_project p ON p.id=t.project_id JOIN project_tree tree ON tree.id=p.id
                JOIN t_rd_task_participant owner ON owner.task_id=t.id AND owner.role='OWNER' AND owner.user_id=:personId
                WHERE tree.archived=0 AND (%s)
                ) person_work
                """.formatted(taskScope.predicate());
        return bind(sql, id, dates).params(taskScope.parameters())
                .query(WorkStats.class).single();
    }

    private JdbcClient.StatementSpec bind(String sql, long id, Dates dates) {
        return jdbc.sql(sql).param("personId", id).param("businessDate", dates.businessDate())
                .param("monthStart", dates.monthStart()).param("yearStart", dates.yearStart())
                .param("superOverdueDays", dates.superOverdueDays());
    }

    record Person(String userNo, String displayName, String departmentName, String jobTitle, String phone,
                  String email, String status, String employmentStatus) {
    }

    record Dates(LocalDate businessDate, LocalDate monthStart, LocalDate yearStart, int superOverdueDays) {
    }
}
