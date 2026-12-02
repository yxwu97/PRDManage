package com.prdmanage.module.rd;

import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.rd.RdTypes.ActiveTaskSummary;
import com.prdmanage.module.rd.RdTypes.UnpackagedTaskSummary;
import java.time.LocalDate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class RdTaskSummaryMapper {
    private final JdbcClient jdbc;

    RdTaskSummaryMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    UnpackagedTaskSummary unpackagedSummary(long projectId, SqlScope taskScope) {
        var query = new RdQueries();
        query.where("t.project_id=:projectId", "projectId", projectId);
        query.where("t.package_id IS NULL");
        query.scope(taskScope);
        return query.bind(jdbc, "SELECT " + RdTaskSql.COUNTS + " FROM t_rd_task t" + query.whereSql())
                .query(UnpackagedTaskSummary.class).single();
    }

    ActiveTaskSummary activeSummary(SqlScope projectScope, SqlScope taskScope, LocalDate businessDate) {
        var query = new RdQueries();
        query.where("tree.archived=0 AND p.status<>'CLOSED'");
        query.wherePrefixedScope(projectScope, "activeProject_");
        SqlScope scope = RdQueries.prefixedScope(taskScope, "activeTask_");
        var sql = RdQueries.PROJECT_TREE + """
                SELECT COUNT(DISTINCT p.id) AS active_project_count,COUNT(t.id) AS active_task_count,
                    COUNT(CASE WHEN %s THEN 1 END) AS completed_task_count,
                    COUNT(CASE WHEN %s THEN 1 END) AS uncompleted_task_count,
                    COUNT(CASE WHEN %s THEN 1 END) AS overdue_task_count
                FROM t_rd_project p JOIN project_tree tree ON tree.id=p.id
                LEFT JOIN t_rd_task t ON t.project_id=p.id AND (%s)
                """.formatted(RdTaskSql.COMPLETED, RdTaskSql.UNCOMPLETED, RdTaskSql.OVERDUE, scope.predicate());
        return query.bind(jdbc, sql + query.whereSql()).param("businessDate", businessDate).params(scope.parameters())
                .query(ActiveTaskSummary.class).single();
    }
}
