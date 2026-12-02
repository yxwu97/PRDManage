package com.prdmanage.module.overview;

import static com.prdmanage.module.overview.OverviewTypes.*;
import static com.prdmanage.module.rd.RdTaskSql.*;

import com.prdmanage.common.PageResult;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class WorkbenchRdReader {
    private static final String RECENT_SCOPE = """
            FROM scoped_rd_tasks t
            JOIN rd_projects r ON r.id=t.project_id
            JOIN t_rd_task_participant p ON p.task_id=t.id AND p.role='OWNER' AND p.user_id=:recentOwnerId
            WHERE
            """;
    private final JdbcClient jdbc;

    WorkbenchRdReader(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<ActiveRdProject> activeProjects(OverviewQuery query, String scope) {
        return query.bind(jdbc, scope + """
                , progress AS (
                  SELECT t.project_id,COUNT(*) task_count,
                    COUNT(CASE WHEN %s THEN 1 END) completed_count,
                    COUNT(CASE WHEN %s THEN 1 END) uncompleted_count,
                    COUNT(CASE WHEN %s THEN 1 END) overdue_count
                  FROM scoped_rd_tasks t GROUP BY t.project_id
                )
                SELECT r.id,r.project_no,r.name,r.status,u.display_name manager_name,r.planned_end_date,
                  COALESCE(p.task_count,0) task_count,COALESCE(p.completed_count,0) completed_count,
                  COALESCE(p.uncompleted_count,0) uncompleted_count,COALESCE(p.overdue_count,0) overdue_count
                FROM rd_projects r
                LEFT JOIN progress p ON p.project_id=r.id
                LEFT JOIN t_user u ON u.id=r.manager_id
                WHERE r.status<>'CLOSED'
                ORDER BY overdue_count DESC,uncompleted_count DESC,r.name,r.id
                """.formatted(COMPLETED, UNCOMPLETED, OVERDUE)).query(ActiveRdProject.class).list();
    }

    int uncompletedCount(OverviewQuery query, String scope) {
        return query.bind(jdbc, scope + "SELECT COUNT(*) FROM scoped_rd_tasks t WHERE " + UNCOMPLETED)
                .query(Integer.class).single();
    }

    List<CurrentRdOwner> currentByOwner(OverviewQuery query, String scope) {
        return query.bind(jdbc, scope + """
                SELECT p.user_id,COALESCE(u.display_name,'未分派') display_name,u.user_no,
                  COUNT(*) uncompleted_count,COUNT(CASE WHEN %s THEN 1 END) overdue_count
                FROM scoped_rd_tasks t
                LEFT JOIN t_rd_task_participant p ON p.task_id=t.id AND p.role='OWNER'
                LEFT JOIN t_user u ON u.id=p.user_id
                WHERE %s
                GROUP BY p.user_id,u.display_name,u.user_no
                ORDER BY p.user_id IS NULL,overdue_count DESC,uncompleted_count DESC,p.user_id
                """.formatted(OVERDUE, UNCOMPLETED)).query(CurrentRdOwner.class).list();
    }

    PageResult<RecentRdTask> recent(OverviewQuery query, String scope, long actor, RdSort sort,
                                   OverviewQuery.Page page) {
        query.put("recentOwnerId", actor).put("limit", page.size()).put("offset", page.offset());
        String order = sort == RdSort.UPDATE_DESC ? "t.update_time DESC,t.id DESC"
                : "t.planned_end_date IS NULL,t.planned_end_date,t.id";
        var rows = query.bind(jdbc, scope + """
                SELECT t.id,t.task_no,t.name,t.status,t.project_id,r.name project_name,t.planned_end_date,
                  COALESCE(%s,FALSE) overdue
                """.formatted(OVERDUE) + RECENT_SCOPE + UNCOMPLETED + " ORDER BY " + order + " LIMIT :limit OFFSET :offset")
                .query(RecentRdTask.class).list();
        int total = query.bind(jdbc, scope + "SELECT COUNT(*) " + RECENT_SCOPE + UNCOMPLETED)
                .query(Integer.class).single();
        return new PageResult<>(rows, total, page.num(), page.size());
    }
}
