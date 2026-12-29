package com.prdmanage.module.performance.review;

import static com.prdmanage.module.performance.review.ReviewAdjustmentTypes.*;

import com.prdmanage.common.PageResult;
import com.prdmanage.module.performance.review.ReviewPeriodMapper.Period;
import com.prdmanage.module.system.SystemChecks;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewAdjustmentHistoryMapper {
    private final JdbcClient db;

    public ReviewAdjustmentHistoryMapper(JdbcClient db) { this.db=db; }

    private static final String SELECT = ReviewAdjustmentQueryMapper.CHANGE + """
            ,CAST(c.user_id AS CHAR) AS userId,historical_role.code AS roleCode,c.indicator,c.source_type AS sourceType,c.source_key AS sourceKey,
            c.event_key AS eventKey,c.request_id AS requestId,c.description,c.cutoff_date AS cutoffDate,
            c.rule_version AS ruleVersion
            """;
    private static final String TASK_DATES = """
            ,COALESCE(i.business_no,IF(i.source_type='RD_TASK',NULL,i.source_key)) AS businessNo,
            i.planned_on AS plannedOn,i.completed_on AS completedOn,i.overdue_days AS overdueDays
            """;
    private static final String HISTORY = """
            FROM t_review_adjustment_change c JOIN t_user u ON u.id=c.user_id
            LEFT JOIN t_user a ON a.id=c.actor_id
            JOIN t_review_sheet s ON s.user_id=c.user_id AND s.month=c.month
                AND s.revision=IF(c.operation IN ('REMOVE','CLEAR_ZERO'),c.from_revision,c.to_revision)
            LEFT JOIN t_review_role historical_role ON historical_role.id=s.role_id
            """;
    private static final String TASK = """
            JOIN t_review_input i ON i.month=s.month AND i.revision=s.revision
                AND i.source_type=c.source_type AND i.source_key=c.source_key
            JOIN t_review_task t ON t.sheet_id=s.id AND t.input_id=i.id AND t.indicator=c.indicator
            """+ReviewAccessMapper.FACT;
    private static final String EVENT = """
            JOIN t_review_event e ON e.sheet_id=s.id AND e.event_key=c.event_key AND e.indicator=c.indicator
            """;
    // A list ADD that replaces ZERO also creates two changes. Deduplicate before paging
    // for both origins while leaving event-specific lookups independent.
    private static final String BATCH = """
            IF(EXISTS (
                SELECT 1 FROM t_review_adjustment_change c2
                JOIN t_review_sheet s2 ON s2.user_id=c2.user_id AND s2.month=c2.month
                    AND s2.revision=IF(c2.operation IN ('REMOVE','CLEAR_ZERO'),c2.from_revision,c2.to_revision)
                JOIN t_review_event e2 ON e2.sheet_id=s2.id AND e2.event_key=c2.event_key AND e2.indicator=c2.indicator
                WHERE c2.month=c.month AND c2.user_id=c.user_id AND c2.indicator=c.indicator
                    AND c2.to_revision=c.to_revision AND c2.id>c.id
            ),0,1) AS batchImpact
            """;

    private static String historicalRoleAccess(Scope scope) {
        if (scope.writer().admin() || scope.writer().memberRole()==null) return "";
        return " AND (historical_role.code NOT IN ('SUPPORT_LEAD','RD_LEAD') OR (("
                +scope.originalPeople().predicate()+") AND ("+scope.originalSources().predicate()+")))";
    }

    // A carried deduction belongs to today's task, its audit belongs to the earlier sheet.
    // Evaluate source permissions using that revision's fact even if the owner has changed.
    private static String visibleTaskChange(Scope scope,String changeId) {
        return "EXISTS (SELECT 1 "+HISTORY+TASK
                +" WHERE c.id="+changeId+" AND ("+scope.people().predicate()+") AND ("
                +scope.sources().predicate()+")"+historicalRoleAccess(scope)+")";
    }

    static String auditJoinGuard(Scope scope) {
        if (scope.writer().admin()) return "";
        return " AND (k.input_id IS NULL OR "+visibleTaskChange(scope,"k.change_id")+")";
    }

    // The previous description embedded in a later change can predate the current duty.
    static String priorAuditAccess(Scope scope) {
        if (scope.writer().admin()) return "";
        return """
            ,IF(c.source_type IS NULL OR c.before_value IS NULL OR EXISTS (
                SELECT 1 FROM t_review_sheet ps
                JOIN t_review_task pt ON pt.sheet_id=ps.id
                JOIN t_review_input pi ON pi.id=pt.input_id
                WHERE ps.month=c.month AND ps.user_id=c.user_id AND ps.revision=c.from_revision
                AND pt.indicator=c.indicator AND pi.source_type=c.source_type AND pi.source_key=c.source_key
                AND
            """+visibleTaskChange(scope,"pt.adjustment_change_id")+"),1,0) AS priorAuditAllowed";
    }

    private static String from(Scope scope,Filter filter,Map<String,Object> params) {
        boolean task=automatic(filter.indicator());
        params.put("user",filter.userId());
        params.put("key",filter.indicator());
        String sql=HISTORY+(task?TASK:EVENT)+"""
                WHERE c.month=:month AND c.user_id=:user AND c.indicator=:key AND c.to_revision<=:revision
                """+" AND ("+scope.people().predicate()+")";
        if (task) {
            params.putAll(scope.sources().parameters());
            sql+=" AND ("+scope.sources().predicate()+")"+historicalRoleAccess(scope);
        }
        return sql;
    }

    Map<String,Object> change(Period p,Scope scope,Filter filter,long change) {
        var params=ReviewAdjustmentQueryMapper.parameters(p,scope);
        String sql="SELECT "+SELECT+from(scope,filter,params)+" AND c.id=:change";
        return db.sql(sql).params(params).param("change",change).query().listOfRows().stream()
                .findFirst().orElseThrow(ReviewErrors::missing);
    }

    PageResult<Map<String,Object>> history(Period p,Scope scope,Filter filter,Locator locator,Long focusRevision) {
        var params=ReviewAdjustmentQueryMapper.parameters(p,scope);
        String sql=from(scope,filter,params);
        String batch="1 AS batchImpact";
        if (locator.sourceType()!=null) {
            sql+=" AND c.source_type=:source AND c.source_key=:sourceKey";
            params.put("source",locator.sourceType());
            params.put("sourceKey",locator.sourceKey());
        } else if (locator.eventKey()!=null) {
            sql+=" AND c.event_key=:event";
            params.put("event",locator.eventKey());
        } else if (!automatic(filter.indicator())) {
            batch=BATCH;
            if (locator.batchRevision()!=null) {
                sql+=" AND c.to_revision=:batchRevision";
                params.put("batchRevision",locator.batchRevision());
            }
        }
        var paging=filter.paging();
        if (focusRevision!=null) {
            // Count only newer changes in this authorized history, using exactly the page sort order.
            int newer=db.sql("SELECT COUNT(*) "+sql+" AND (c.to_revision>:rev OR (c.to_revision=:rev AND c.id>:id))")
                    .params(params).param("rev",focusRevision).param("id",locator.changeId()).query(Integer.class).single();
            paging=SystemChecks.page(1+newer/paging.size(),paging.size());
        }
        String projection=automatic(filter.indicator())?SELECT+TASK_DATES+priorAuditAccess(scope):SELECT;
        return ReviewAdjustmentQueryMapper.page(db,projection+","+batch,sql,params,
                "c.to_revision DESC,c.id DESC",paging);
    }
}
