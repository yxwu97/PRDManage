package com.prdmanage.module.overview;

import static com.prdmanage.module.overview.OverviewTypes.*;

import com.prdmanage.common.PageResult;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class WorkbenchIssueReader {
    private static final String OPEN = "i.status<>'CLOSED'";
    private static final String OWNER_FIELDS = "p.user_id,COALESCE(u.display_name,'未分派') display_name,u.user_no";
    private static final String OWNER_GROUP = """
            FROM scoped_issues i
            LEFT JOIN t_issue_participant p ON p.issue_id=i.id AND p.role='OWNER'
            LEFT JOIN t_user u ON u.id=p.user_id
            WHERE %s
            GROUP BY p.user_id,u.display_name,u.user_no
            """;
    private static final String PERIOD = "i.proposed_on BETWEEN :yearStart AND :day";
    private static final String RECENT_SCOPE = """
            FROM scoped_issues i
            JOIN t_issue_participant p ON p.issue_id=i.id AND p.role='OWNER' AND p.user_id=:recentOwnerId
            """;
    private final JdbcClient jdbc;

    WorkbenchIssueReader(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    int openCount(OverviewQuery query, String scope) {
        return query.bind(jdbc, "WITH " + scope + "SELECT COUNT(*) FROM scoped_issues i WHERE " + OPEN)
                .query(Integer.class).single();
    }

    List<CurrentIssueOwner> currentByOwner(OverviewQuery query, String scope) {
        return query.bind(jdbc, "WITH " + scope + """
                SELECT %s,COUNT(*) open_count,SUM(CASE WHEN %s THEN 1 ELSE 0 END) overdue_count
                """.formatted(OWNER_FIELDS, CockpitSql.openOverdue()) + OWNER_GROUP.formatted(OPEN) + """
                ORDER BY p.user_id IS NULL,open_count DESC,p.user_id
                """).query(CurrentIssueOwner.class).list();
    }

    IssuePeriods periods(OverviewQuery query, String scope, LocalDate date) {
        query.put("monthStart", date.withDayOfMonth(1)).put("yearStart", date.withDayOfYear(1));
        var totals = query.bind(jdbc, "WITH " + scope + """
                SELECT COUNT(CASE WHEN i.proposed_on>=:monthStart THEN 1 END) month_total,COUNT(*) year_total
                FROM scoped_issues i WHERE
                """ + PERIOD).query(PeriodTotals.class).single();
        var owners = query.bind(jdbc, "WITH " + scope + """
                SELECT %s,
                  COUNT(CASE WHEN i.proposed_on>=:monthStart AND i.status IN ('RESOLVED','CLOSED') THEN 1 END) month_done,
                  COUNT(CASE WHEN i.proposed_on>=:monthStart AND i.status IN ('UNASSIGNED','IN_PROGRESS') THEN 1 END) month_open,
                  COUNT(CASE WHEN i.status IN ('RESOLVED','CLOSED') THEN 1 END) year_done,
                  COUNT(CASE WHEN i.status IN ('UNASSIGNED','IN_PROGRESS') THEN 1 END) year_open
                """.formatted(OWNER_FIELDS) + OWNER_GROUP.formatted(PERIOD) + """
                ORDER BY p.user_id IS NULL,p.user_id
                """).query(OwnerPeriods.class).list();
        return new IssuePeriods(
                new IssuePeriod(totals.monthTotal(), owners.stream()
                        .filter(row -> row.monthDone() + row.monthOpen() > 0).map(OwnerPeriods::month).toList()),
                new IssuePeriod(totals.yearTotal(), owners.stream().map(OwnerPeriods::year).toList()));
    }

    PageResult<RecentIssue> recent(OverviewQuery query, String scope, long actor, IssueSort sort, OverviewQuery.Page page) {
        query.put("recentOwnerId", actor).put("limit", page.size()).put("offset", page.offset());
        String order = sort == IssueSort.PRIORITY ? "i.priority_item_id IS NULL,d.sort_order," : "";
        var rows = query.bind(jdbc, "WITH " + scope + """
                SELECT i.id,i.version,i.issue_no,i.title,i.type,i.status,i.priority_item_id,d.label priority_label,i.proposed_on,
                       EXISTS(SELECT 1 FROM t_issue_oa_source os WHERE os.issue_id=i.id) has_oa_source
                """ + RECENT_SCOPE + """
                LEFT JOIN t_dictionary_item d ON d.id=i.priority_item_id
                WHERE
                """ + OPEN + " ORDER BY " + order + "i.proposed_on DESC,i.id DESC LIMIT :limit OFFSET :offset")
                .query(RecentIssue.class).list();
        int total = query.bind(jdbc, "WITH " + scope + "SELECT COUNT(*) " + RECENT_SCOPE + "WHERE " + OPEN)
                .query(Integer.class).single();
        return new PageResult<>(rows, total, page.num(), page.size());
    }

    record PeriodTotals(int monthTotal, int yearTotal) {}

    record OwnerPeriods(Long userId, String displayName, String userNo, int monthDone, int monthOpen,
                        int yearDone, int yearOpen) {
        PeriodIssueOwner month() {
            return new PeriodIssueOwner(userId, displayName, userNo, monthDone, monthOpen);
        }

        PeriodIssueOwner year() {
            return new PeriodIssueOwner(userId, displayName, userNo, yearDone, yearOpen);
        }
    }
}
