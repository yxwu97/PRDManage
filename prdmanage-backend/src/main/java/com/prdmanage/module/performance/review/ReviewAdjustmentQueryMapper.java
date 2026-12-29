package com.prdmanage.module.performance.review;

import static com.prdmanage.module.performance.review.ReviewAdjustmentTypes.*;

import com.prdmanage.common.PageResult;
import com.prdmanage.module.performance.review.ReviewPeriodMapper.Period;
import com.prdmanage.module.system.SystemChecks;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewAdjustmentQueryMapper {
    private final JdbcClient db;

    public ReviewAdjustmentQueryMapper(JdbcClient db) { this.db=db; }

    private static final String PERSON = """
            CAST(s.user_id AS CHAR) AS userId, m.display_name AS displayName,u.user_no AS userNo,
            r.code AS roleCode, CAST(s.version AS CHAR) AS version,
            IF(s.self_confirmation IS NULL AND s.approval IS NULL AND s.state<>'FROZEN',0,1) AS locked
            """;
    private static final String MEMBERS = """
            JOIN t_review_member m ON m.user_id=s.user_id AND m.month=s.month AND m.in_roster=1
            JOIN t_user u ON u.id=m.user_id LEFT JOIN t_review_role r ON r.id=s.role_id
            """;

    static Map<String,Object> parameters(Period period,Scope scope) {
        var params=new HashMap<String,Object>(scope.people().parameters());
        params.putAll(scope.sources().parameters());
        params.putAll(scope.originalSources().parameters());
        params.put("month",period.month());
        params.put("revision",period.revision());
        return params;
    }

    private static String peopleWhere(Scope scope,Long user,Map<String,Object> params) {
        String criteria=" WHERE s.month=:month AND s.revision=:revision AND EXISTS (SELECT 1 FROM t_review_member rm "
                +"WHERE rm.month=s.month AND rm.user_id=s.user_id AND rm.in_roster=1) AND ("+scope.people().predicate()+")";
        if (user!=null) {
            params.put("user",user);
            criteria+=" AND s.user_id=:user";
        }
        return criteria;
    }

    Map<String,Object> person(Period p,Scope scope,long user) {
        var params=parameters(p,scope);
        String sql="SELECT "+PERSON+",IF("+scope.originalPeople().predicate()+",1,0) AS originalPerson FROM t_review_sheet s "
                +MEMBERS+peopleWhere(scope,user,params);
        return db.sql(sql).params(params).query().listOfRows().stream().findFirst().orElseThrow(ReviewErrors::missing);
    }

    PageResult<Map<String,Object>> people(Period p,Scope scope,Filter filter) {
        var params=parameters(p,scope);
        String from=" FROM t_review_sheet s "+MEMBERS+peopleWhere(scope,filter.userId(),params);
        if (!filter.q().isEmpty()) {
            params.put("q",filter.q());
            from+=" AND (LOCATE(:q,m.display_name)>0 OR LOCATE(:q,u.user_no)>0)";
        }
        return page(db,PERSON,from,params,"s.user_id",filter.paging());
    }

    Map<String,Object> eventInfo(Period p,long user,String indicator) {
        return db.sql("""
            SELECT l.provider, COUNT(CASE WHEN e.status='VERIFIED' THEN 1 END) AS eventCount,
                   COUNT(CASE WHEN e.status='ZERO' THEN 1 END) AS zeroCount
            FROM t_review_sheet s
            LEFT JOIN t_review_line l ON l.sheet_id=s.id AND l.indicator=?
            LEFT JOIN t_review_event e ON e.sheet_id=s.id AND e.indicator=?
            WHERE s.month=? AND s.revision=? AND s.user_id=?
            GROUP BY l.provider
            """).params(indicator,indicator,p.month(),p.revision(),user).query().singleRow();
    }

    List<String> writableRoles(Period p,Scope scope,Long user) {
        var writer=scope.writer();
        if (writer.rolePending() || "FROZEN".equals(p.state()) || !writer.admin() && writer.memberRole()==null) return List.of();
        var params=parameters(p,scope);
        String sql="SELECT DISTINCT r.code FROM t_review_sheet s "+MEMBERS+peopleWhere(scope,user,params)+"""
                 AND r.code IS NOT NULL AND s.self_confirmation IS NULL AND s.approval IS NULL AND s.state<>'FROZEN'
                """;
        if (!writer.admin()) {
            params.put("actor",writer.actor());
            params.put("role",writer.memberRole());
            sql+=" AND s.user_id<>:actor AND r.code=:role";
            if (writer.checkAssignment()) sql+=" AND s.role_id="+ReviewAccessMapper.EFFECTIVE_ROLE;
        }
        return db.sql(sql).params(params).query(String.class).list();
    }

    static PageResult<Map<String,Object>> page(JdbcClient db,String projection,String from,Map<String,Object> params,
                                                String order,SystemChecks.Page requested) {
        return page(db,projection,from,params,order,requested,null);
    }

    private static PageResult<Map<String,Object>> page(JdbcClient db,String projection,String from,Map<String,Object> params,
                                                       String order,SystemChecks.Page requested,String links) {
        int total=db.sql("SELECT COUNT(*) "+from).params(params).query(Integer.class).single();
        int last=total==0?1:1+(total-1)/requested.size();
        var page=SystemChecks.page(Math.min(last,requested.number()),requested.size());
        if (total==0) return new PageResult<>(List.of(),0,page.number(),page.size());
        String selected=from+" ORDER BY "+order+" LIMIT :size OFFSET :offset";
        // Sort compact authorized keys first. Only fetch full evidence and audit JSON for this page.
        if (links!=null) selected=" FROM (SELECT k.* "+selected+") k "+links+" ORDER BY "+order;
        var items=db.sql("SELECT "+projection+" "+selected)
                .params(params).param("size",page.size()).param("offset",page.offset()).query().listOfRows();
        return new PageResult<>(items,total,page.number(),page.size());
    }

    // Build a single stream of authorized identities. The same stream is used for the count and page.
    private static String keys(Period p,Scope scope,Filter filter,Map<String,Object> params) {
        String where=peopleWhere(scope,filter.userId(),params);
        if (filter.indicator()!=null) params.put("key",filter.indicator());
        String manual="""
                SELECT s.id sheet_id,s.user_id,e.indicator COLLATE utf8mb4_0900_ai_ci indicator,NULL input_id,e.event_key,NULL source_type,
                       e.event_key row_key,e.adjustment_change_id change_id
                FROM t_review_sheet s JOIN t_user u ON u.id=s.user_id STRAIGHT_JOIN t_review_event e ON e.sheet_id=s.id
                """ + where + " AND s.role_id IS NOT NULL AND e.status='VERIFIED' AND e.indicator IN ('STANDARD','TRAINING','CUSTOMER','MANAGEMENT','PROPOSAL')";
        // Preserve past registration records without exposing them as current member indicators.
        if (ReviewRuleSet.V3.version.equals(p.ruleVersion())) {
            manual+="""
                     AND (e.indicator<>'MANAGEMENT' OR EXISTS (
                        SELECT 1 FROM t_review_role mr WHERE mr.id=s.role_id AND mr.code IN ('SUPPORT_LEAD','RD_LEAD')))
                    """;
        }
        if (filter.indicator()!=null && !automatic(filter.indicator())) return manual+" AND e.indicator=:key";
        String tasks="""
                SELECT s.id sheet_id,s.user_id,t.indicator,i.id input_id,NULL event_key,
                       i.source_type,i.source_key row_key,t.adjustment_change_id change_id
                FROM t_review_sheet s JOIN t_user u ON u.id=s.user_id
                JOIN t_review_task t ON t.sheet_id=s.id
                JOIN t_review_input i ON i.id=t.input_id AND i.month=s.month AND i.revision=s.revision
                """ + ReviewAccessMapper.FACT + where + """
                 AND i.state='INCLUDED' AND i.overdue_days>0 AND t.indicator IN ('SUPPORT','RD')
                 AND ((i.source_type='RD_TASK')=(t.indicator='RD')) AND
                """ + scope.sources().predicate();
        if (filter.indicator()!=null) return tasks+" AND t.indicator=:key";
        return tasks+" UNION ALL "+manual;
    }

    private static final String TITLE="""
            CASE WHEN i.id IS NOT NULL THEN i.label
                WHEN e.indicator='STANDARD' THEN '规范违规'
                WHEN e.indicator='MANAGEMENT' THEN '未按制度执行'
                WHEN e.kind='PLANNED' THEN '按计划完成' WHEN e.kind='EXTRA' THEN '超额培训'
                WHEN e.kind='MISSED' THEN '未完成培训' WHEN e.kind='GENERAL' THEN '一般投诉'
                WHEN e.kind='SERIOUS' THEN '严重投诉' WHEN e.kind='MAJOR' THEN '重大投诉'
                WHEN e.kind='PRAISE' THEN '终端客户正式书面表扬'
                WHEN e.kind='PROPOSAL' THEN '合理化建议及提案' ELSE COALESCE(l.title,e.kind) END
            """;
    private static final String NUMBER="COALESCE(i.business_no,IF(i.source_type='RD_TASK',NULL,i.source_key),e.evidence_ref)";
    // A legacy edit retains the event's earlier explanation. Only the audit text belongs to the last actor.
    private static final String DESCRIPTION="COALESCE(c.description,e.description)";
    private static String links(Scope scope) {
        return """
            JOIN t_review_sheet s ON s.id=k.sheet_id
            """+MEMBERS+"""
            LEFT JOIN t_review_input i ON i.id=k.input_id
            LEFT JOIN t_review_task t ON t.sheet_id=k.sheet_id AND t.input_id=k.input_id
            LEFT JOIN t_review_event e ON e.sheet_id=k.sheet_id AND e.event_key=k.event_key
            LEFT JOIN t_review_line l ON l.sheet_id=k.sheet_id AND l.indicator=k.indicator
            LEFT JOIN t_review_adjustment_change decision ON decision.id=k.change_id AND decision.month=s.month
                AND decision.user_id=s.user_id AND decision.indicator=k.indicator AND decision.to_revision<=s.revision
                AND ((decision.source_type=i.source_type AND decision.source_key=i.source_key) OR decision.event_key=e.event_key)
            LEFT JOIN t_review_adjustment_change c ON c.id=decision.id
            """+ReviewAdjustmentHistoryMapper.auditJoinGuard(scope)+"\n"+"""
            LEFT JOIN t_review_sheet changed_sheet ON changed_sheet.month=c.month AND changed_sheet.user_id=c.user_id
                AND changed_sheet.revision=c.to_revision
            LEFT JOIN t_review_role changed_role ON changed_role.id=changed_sheet.role_id
            LEFT JOIN t_user a ON a.id=c.actor_id
            """+ReviewAccessMapper.FACT;
    }

    static final String CHANGE="""
            CAST(c.id AS CHAR) AS changeId,c.operation,c.origin,a.display_name AS changedByName,
            DATE_FORMAT(c.changed_at,'%Y-%m-%dT%H:%i:%s.%fZ') AS changedAt,
            CAST(c.from_revision AS CHAR) AS fromRevision,CAST(c.to_revision AS CHAR) AS toRevision,
            CAST(c.before_value AS CHAR) AS beforeValue,CAST(c.after_value AS CHAR) AS afterValue
            """;
    private static String title(Scope scope) {
        return "CASE WHEN i.id IS NULL OR (("+scope.originalPeople().predicate()+") AND ("+
                scope.originalSources().predicate()+")) THEN "+TITLE+" END";
    }

    private static String projection(Scope scope) {
        return PERSON+","+CHANGE+", changed_role.code AS changedRoleCode,"+title(scope)+" AS title,"+NUMBER+" AS businessNo,"
            + DESCRIPTION + """
            AS description,IF(c.id IS NOT NULL AND NOT (BINARY e.description <=> BINARY c.description),
                e.description,NULL) AS retainedDescription,
            k.indicator, CAST(i.id AS CHAR) AS inputId,i.source_type AS sourceType,i.source_key AS sourceKey,
            i.overdue_days AS overdueDays,decision.fixed_deduction AS fixedDeduction,t.effective_deduction AS effectiveDeduction,
            i.planned_on AS plannedOn,i.completed_on AS completedOn,f.node_name AS nodeName,
            f.completion_field AS completionField,t.scope_reason AS scopeReason,e.event_key AS eventKey,
            e.kind,e.quantity,e.recognized_points AS recognizedPoints,e.provider,e.evidence_ref AS evidenceRef,
            l.score,s.total
            """+",IF("+scope.originalPeople().predicate()+",1,0) AS originalPerson,"
            +"IF("+scope.originalSources().predicate()+",1,0) AS originalSource";
    }
    private static final String ORDER="""
            k.user_id,FIELD(k.indicator,'SUPPORT','RD','STANDARD','TRAINING','CUSTOMER','MANAGEMENT','PROPOSAL'),
            k.source_type,k.row_key,k.input_id,k.sheet_id
            """;

    PageResult<Map<String,Object>> list(Period p,Scope scope,Filter filter) {
        var params=parameters(p,scope);
        String from=" FROM ("+keys(p,scope,filter,params)+") k ";
        String links=links(scope);
        if (!filter.q().isEmpty()) {
            params.put("q",filter.q());
            from+=links+" WHERE LOCATE(:q,"+NUMBER+")>0 OR LOCATE(:q,"+title(scope)+")>0"
                    +" OR LOCATE(:q,c.description)>0 OR LOCATE(:q,e.description)>0";
        }
        return page(db,projection(scope),from,params,ORDER,filter.paging(),links);
    }

    Map<String,Object> detail(Period p,Scope scope,Filter filter,Locator locator) {
        var params=parameters(p,scope);
        String from=" FROM ("+keys(p,scope,filter,params)+") k "+links(scope);
        String clause;
        if (locator.inputId()!=null) {
            clause="k.input_id=:input";
            params.put("input",locator.inputId());
        } else if (locator.eventKey()!=null) {
            clause="k.event_key=:event";
            params.put("event",locator.eventKey());
        } else {
            clause="k.source_type=:source AND k.row_key=:sourceKey";
            params.put("source",locator.sourceType());
            params.put("sourceKey",locator.sourceKey());
        }
        return db.sql("SELECT "+projection(scope)+ReviewAdjustmentHistoryMapper.priorAuditAccess(scope)
                +from+" WHERE "+clause).params(params).query().listOfRows().stream()
                .findFirst().orElseThrow(ReviewErrors::missing);
    }
}
