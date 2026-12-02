package com.prdmanage.module.overview;

import static com.prdmanage.module.overview.OverviewTypes.*;

import com.prdmanage.common.PageResult;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class WorkbenchPresalesReader {
    private static final String OPEN = "i.status<>'CLOSED'";
    private static final String RECENT_SCOPE = """
            FROM scoped_presales i
            JOIN t_presales_support_participant p ON p.support_id=i.id AND p.role='OWNER' AND p.user_id=:recentOwnerId
            """;
    private final JdbcClient jdbc;

    WorkbenchPresalesReader(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    int openCount(OverviewQuery query, String scope) {
        return query.bind(jdbc, scope + "SELECT COUNT(*) FROM scoped_presales i WHERE " + OPEN)
                .query(Integer.class).single();
    }

    List<CurrentIssueOwner> currentByOwner(OverviewQuery query, String scope) {
        return query.bind(jdbc, scope + """
                SELECT p.user_id,COALESCE(u.display_name,'未分派') display_name,u.user_no,
                  COUNT(*) open_count,COUNT(CASE WHEN %s THEN 1 END) overdue_count
                FROM scoped_presales i
                LEFT JOIN t_presales_support_participant p ON p.support_id=i.id AND p.role='OWNER'
                LEFT JOIN t_user u ON u.id=p.user_id
                WHERE %s
                GROUP BY p.user_id,u.display_name,u.user_no
                ORDER BY p.user_id IS NULL,open_count DESC,p.user_id
                """.formatted(CockpitSql.openOverdue(), OPEN)).query(CurrentIssueOwner.class).list();
    }

    PageResult<RecentPresales> recent(OverviewQuery query, String scope, long actor, PresalesSort sort,
                                     OverviewQuery.Page page) {
        query.put("recentOwnerId", actor).put("limit", page.size()).put("offset", page.offset());
        String order = sort == PresalesSort.IMPORTANCE ? "i.importance_item_id IS NULL,d.sort_order," : "";
        var rows = query.bind(jdbc, scope + """
                SELECT i.id,i.support_no,i.title,i.status,i.importance_item_id,d.label importance_label,i.proposed_on,
                  i.expected_completion_date,i.required_completion_date
                """ + RECENT_SCOPE + """
                LEFT JOIN t_dictionary_item d ON d.id=i.importance_item_id
                WHERE
                """ + OPEN + " ORDER BY " + order + "i.proposed_on DESC,i.id DESC LIMIT :limit OFFSET :offset")
                .query(RecentPresales.class).list();
        int total = query.bind(jdbc, scope + "SELECT COUNT(*) " + RECENT_SCOPE + "WHERE " + OPEN)
                .query(Integer.class).single();
        return new PageResult<>(rows, total, page.num(), page.size());
    }
}
