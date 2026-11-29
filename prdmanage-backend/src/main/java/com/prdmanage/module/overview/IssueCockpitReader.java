package com.prdmanage.module.overview;

import static com.prdmanage.module.overview.OverviewTypes.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class IssueCockpitReader {
    private static final String UNASSIGNED = """
            NOT EXISTS (SELECT 1 FROM t_issue_participant p WHERE p.issue_id=i.id AND p.role='OWNER')
            """;
    private static final String SELECTED_OWNERS = """
            EXISTS (SELECT 1 FROM t_issue_participant p WHERE p.issue_id=i.id AND p.role='OWNER'
              AND p.user_id IN (:ownerIds))
            """;
    private static final String OWNER_JOIN = """
            JOIN t_issue_participant p ON p.issue_id=i.id AND p.role='OWNER' AND p.user_id IN (:ownerIds)
            """;
    private static final String DATES = """
            , dates AS (
              SELECT CAST(:historyStart AS DATE) trend_date
              UNION ALL
              SELECT DATE_ADD(trend_date,INTERVAL 1 DAY) FROM dates WHERE trend_date<:historyEnd
            )
            """;
    private static final String DAILY_SCOPE = """
            FROM dates d JOIN scoped_issues i ON i.proposed_on<=d.trend_date
              AND i.required_completion_date<d.trend_date
              AND (i.status<>'CLOSED' OR i.end_date>d.trend_date)
            """;
    static final String OWNER_SUMMARY = """
            SELECT p.user_id owner_id,COALESCE(u.display_name,'未分派') display_name,u.user_no,
              COUNT(CASE WHEN %1$s THEN 1 END) overdue,
              COUNT(CASE WHEN %1$s AND DATEDIFF(:day,i.required_completion_date)>:superOverdueDays THEN 1 END)
                super_overdue,
              COUNT(CASE WHEN i.status IN ('RESOLVED','CLOSED') AND i.completion_date BETWEEN :monthStart AND :day
                THEN 1 END) month_completed,
              COUNT(CASE WHEN i.status<>'CLOSED' THEN 1 END) open_count
            FROM scoped_issues i
            LEFT JOIN t_issue_participant p ON p.issue_id=i.id AND p.role='OWNER'
            LEFT JOIN t_user u ON u.id=p.user_id
            GROUP BY p.user_id,u.display_name,u.user_no
            HAVING overdue>0 OR month_completed>0 OR open_count>0
            ORDER BY p.user_id IS NULL,overdue DESC,open_count DESC,month_completed DESC,u.display_name,p.user_id
            """.formatted(CockpitSql.openOverdue());
    static final String DAILY_BY_OWNERS = DATES + "SELECT p.user_id owner_id,d.trend_date date,COUNT(*) overdue "
            + DAILY_SCOPE + OWNER_JOIN + " WHERE i.required_completion_date<:historyEnd GROUP BY p.user_id,d.trend_date";
    static final String CURRENT_BY_OWNERS = "SELECT p.user_id owner_id,COUNT(*) overdue FROM scoped_issues i "
            + OWNER_JOIN + " WHERE " + CockpitSql.openOverdue() + " GROUP BY p.user_id";

    private final JdbcClient jdbc;

    IssueCockpitReader(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    IssueOverdue current(OverviewQuery query, String scope) {
        return query.bind(jdbc, "WITH " + scope + """
                SELECT COUNT(*) overdue,
                  COALESCE(SUM(DATEDIFF(:day,i.required_completion_date)>:superOverdueDays),0) super_overdue
                FROM scoped_issues i
                WHERE
                """ + CockpitSql.openOverdue()).query(IssueOverdue.class).single();
    }

    List<IssueOwnerOverdue> byOwner(OverviewQuery query, String scope, LocalDate day) {
        query.put("monthStart", day.withDayOfMonth(1));
        return query.bind(jdbc, "WITH " + scope + OWNER_SUMMARY).query(IssueOwnerOverdue.class).list();
    }

    List<IssueOwnerOption> ownerOptions(OverviewQuery query, String scope, boolean includeInactive) {
        String status = includeInactive ? "" : "WHERE u.status='ACTIVE'";
        return query.bind(jdbc, "WITH " + scope + """
                SELECT DISTINCT u.id user_id,u.display_name,u.user_no,u.status
                FROM scoped_issues i JOIN t_issue_participant p ON p.issue_id=i.id AND p.role='OWNER'
                JOIN t_user u ON u.id=p.user_id
                """ + status + " ORDER BY u.status='DISABLED',u.display_name,u.id").query(IssueOwnerOption.class).list();
    }

    Map<Long, String> ownerNames(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return jdbc.sql("SELECT id user_id,display_name,user_no,status FROM t_user WHERE id IN (:ids)")
                .param("ids", ids).query(IssueOwnerOption.class).list().stream()
                .collect(Collectors.toMap(IssueOwnerOption::userId, IssueOwnerOption::displayName));
    }

    int missingEndDateCount(OverviewQuery query, String scope, String owner) {
        return query.bind(jdbc, "WITH " + scope + """
                SELECT COUNT(*) FROM scoped_issues i WHERE i.status='CLOSED' AND i.end_date IS NULL
                """ + owner).query(Integer.class).single();
    }

    int currentUnassigned(OverviewQuery query, String scope) {
        return query.bind(jdbc, "WITH " + scope + "SELECT COUNT(*) FROM scoped_issues i WHERE "
                + CockpitSql.openOverdue() + " AND " + UNASSIGNED).query(Integer.class).single();
    }

    Map<Long, Integer> currentByOwners(OverviewQuery query, String scope) {
        return query.bind(jdbc, "WITH " + scope + CURRENT_BY_OWNERS).query(CurrentOwnerOverdue.class).list().stream()
                .collect(Collectors.toMap(CurrentOwnerOverdue::ownerId, CurrentOwnerOverdue::overdue));
    }

    List<IssueDaily> daily(OverviewQuery query, String scope, boolean unassigned) {
        String filter = unassigned ? " AND " + UNASSIGNED : "";
        return query.bind(jdbc, "WITH RECURSIVE " + scope + DATES
                + "SELECT d.trend_date date,COUNT(*) overdue " + DAILY_SCOPE
                + " WHERE i.required_completion_date<:historyEnd" + filter + " GROUP BY d.trend_date")
                .query(IssueDaily.class).list();
    }

    Map<Long, List<IssueDaily>> dailyByOwners(OverviewQuery query, String scope) {
        return query.bind(jdbc, "WITH RECURSIVE " + scope + DAILY_BY_OWNERS).query(DailyOwnerOverdue.class).list().stream()
                .collect(Collectors.groupingBy(DailyOwnerOverdue::ownerId,
                        Collectors.mapping(row -> new IssueDaily(row.date(), row.overdue()), Collectors.toList())));
    }

    List<MonthCount> monthly(OverviewQuery query, String scope, String owner) {
        return query.bind(jdbc, "WITH " + scope + """
                SELECT DATE_FORMAT(i.proposed_on,'%Y-%m') month,COUNT(*) count
                FROM scoped_issues i WHERE i.proposed_on BETWEEN :earliestMonth AND :day
                  AND NOT (i.proposed_on>:previousThrough AND i.proposed_on<:previousNextMonth)
                """ + owner + " GROUP BY month").query(MonthCount.class).list();
    }

    static String ownerFilter(IssueMetricsFilter selection) {
        if (selection.includeTotal()) return "";
        if (selection.ownerIds().isEmpty()) return " AND " + UNASSIGNED;
        if (!selection.unassigned()) return " AND " + SELECTED_OWNERS;
        return " AND (" + SELECTED_OWNERS + " OR " + UNASSIGNED + ")";
    }

    record DailyOwnerOverdue(long ownerId, LocalDate date, int overdue) {}
    record CurrentOwnerOverdue(long ownerId, int overdue) {}
    record MonthCount(String month, int count) {}
}
