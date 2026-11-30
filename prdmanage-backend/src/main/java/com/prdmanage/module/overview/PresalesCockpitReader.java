package com.prdmanage.module.overview;

import static com.prdmanage.module.overview.OverviewTypes.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class PresalesCockpitReader {
    private static final String OPEN = "i.status<>'CLOSED'";
    private static final String UNASSIGNED = """
            NOT EXISTS (SELECT 1 FROM t_presales_support_participant p WHERE p.support_id=i.id AND p.role='OWNER')
            """;
    private static final String SELECTED_OWNERS = """
            EXISTS (SELECT 1 FROM t_presales_support_participant p WHERE p.support_id=i.id
              AND p.role='OWNER' AND p.user_id IN (:ownerIds))
            """;
    private static final String OWNER_JOIN = """
            JOIN t_presales_support_participant p ON p.support_id=i.id AND p.role='OWNER' AND p.user_id IN (:ownerIds)
            """;
    private static final String DATES = """
            , dates AS (
              SELECT CAST(:historyStart AS DATE) trend_date
              UNION ALL
              SELECT DATE_ADD(trend_date,INTERVAL 1 DAY) FROM dates WHERE trend_date<:historyEnd
            )
            """;
    private static final String DAILY_SCOPE = """
            FROM dates d JOIN scoped_presales i ON i.proposed_on<=d.trend_date
              AND (i.status<>'CLOSED' OR i.end_date>d.trend_date)
            """;
    static final String DAILY_SUMMARY = DATES + "SELECT d.trend_date date,COUNT(*) incomplete\n" + DAILY_SCOPE;
    static final String DAILY_BY_OWNERS = DATES + "SELECT p.user_id owner_id,d.trend_date date,COUNT(*) incomplete\n"
            + DAILY_SCOPE + OWNER_JOIN + " GROUP BY p.user_id,d.trend_date";

    private final JdbcClient jdbc;

    PresalesCockpitReader(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    PresalesCount summary(OverviewQuery query, String scope) {
        return query.bind(jdbc, "WITH " + scope + "SELECT COUNT(*) total,COUNT(CASE WHEN " + OPEN
                + " THEN 1 END) incomplete FROM scoped_presales i").query(PresalesCount.class).single();
    }

    List<PresalesOwnerMetrics> byOwner(OverviewQuery query, String scope, LocalDate day) {
        query.put("monthStart", day.withDayOfMonth(1)).put("yearStart", day.withDayOfYear(1));
        return query.bind(jdbc, "WITH " + scope + """
                SELECT p.user_id owner_id,COALESCE(u.display_name,'未分派') display_name,u.user_no,
                  COUNT(CASE WHEN i.status<>'CLOSED' THEN 1 END) incomplete_count,
                  COUNT(CASE WHEN i.status IN ('RESOLVED','CLOSED') AND i.completion_date BETWEEN :monthStart AND :day
                    THEN 1 END) month_completed,
                  COUNT(CASE WHEN i.status IN ('RESOLVED','CLOSED') AND i.completion_date BETWEEN :yearStart AND :day
                    THEN 1 END) year_completed
                FROM scoped_presales i
                LEFT JOIN t_presales_support_participant p ON p.support_id=i.id AND p.role='OWNER'
                LEFT JOIN t_user u ON u.id=p.user_id
                GROUP BY p.user_id,u.display_name,u.user_no
                HAVING incomplete_count>0 OR month_completed>0 OR year_completed>0
                ORDER BY p.user_id IS NULL,incomplete_count DESC,month_completed DESC,year_completed DESC,u.display_name,p.user_id
                """).query(PresalesOwnerMetrics.class).list();
    }

    List<IssueOwnerOption> ownerOptions(OverviewQuery query, String scope, boolean includeInactive) {
        String status = includeInactive ? "" : "WHERE u.status='ACTIVE'";
        return query.bind(jdbc, "WITH " + scope + """
                SELECT DISTINCT u.id user_id,u.display_name,u.user_no,u.status
                FROM scoped_presales i JOIN t_presales_support_participant p ON p.support_id=i.id AND p.role='OWNER'
                JOIN t_user u ON u.id=p.user_id
                """ + status + " ORDER BY u.status='DISABLED',u.display_name,u.id").query(IssueOwnerOption.class).list();
    }

    int missingEndDateCount(OverviewQuery query, String scope, String owner) {
        return query.bind(jdbc, "WITH " + scope + """
                SELECT COUNT(*) FROM scoped_presales i WHERE i.status='CLOSED' AND i.end_date IS NULL
                """ + owner).query(Integer.class).single();
    }

    int currentUnassigned(OverviewQuery query, String scope) {
        return query.bind(jdbc, "WITH " + scope + "SELECT COUNT(*) FROM scoped_presales i WHERE "
                + OPEN + " AND " + UNASSIGNED).query(Integer.class).single();
    }

    Map<Long, Integer> currentByOwners(OverviewQuery query, String scope) {
        return query.bind(jdbc, "WITH " + scope + "SELECT p.user_id owner_id,COUNT(*) incomplete FROM scoped_presales i "
                + OWNER_JOIN + " WHERE " + OPEN + " GROUP BY p.user_id").query(CurrentOwnerIncomplete.class).list().stream()
                .collect(Collectors.toMap(CurrentOwnerIncomplete::ownerId, CurrentOwnerIncomplete::incomplete));
    }

    List<PresalesDaily> daily(OverviewQuery query, String scope, boolean unassigned) {
        String where = unassigned ? " WHERE " + UNASSIGNED : "";
        return query.bind(jdbc, "WITH RECURSIVE " + scope + DAILY_SUMMARY + where + " GROUP BY d.trend_date")
                .query(PresalesDaily.class).list();
    }

    Map<Long, List<PresalesDaily>> dailyByOwners(OverviewQuery query, String scope) {
        return query.bind(jdbc, "WITH RECURSIVE " + scope + DAILY_BY_OWNERS).query(DailyOwnerIncomplete.class).list().stream()
                .collect(Collectors.groupingBy(DailyOwnerIncomplete::ownerId,
                        Collectors.mapping(row -> new PresalesDaily(row.date(), row.incomplete()), Collectors.toList())));
    }

    static String ownerFilter(IssueMetricsFilter selection) {
        if (selection.includeTotal()) return "";
        if (selection.ownerIds().isEmpty()) return " AND " + UNASSIGNED;
        if (!selection.unassigned()) return " AND " + SELECTED_OWNERS;
        return " AND (" + SELECTED_OWNERS + " OR " + UNASSIGNED + ")";
    }

    record DailyOwnerIncomplete(long ownerId, LocalDate date, int incomplete) {}
    record CurrentOwnerIncomplete(long ownerId, int incomplete) {}
}
