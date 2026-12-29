package com.prdmanage.module.performance.review;

import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.system.SystemChecks;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewQueryMapper {
    private final JdbcClient db;

    public ReviewQueryMapper(JdbcClient db) { this.db = db; }

    private static final String FROM="""
        FROM t_review_sheet s JOIN t_review_member m ON m.user_id=s.user_id AND m.month=s.month
        JOIN t_user u ON u.id=m.user_id LEFT JOIN t_review_role r ON r.id=s.role_id
        WHERE s.month=:month AND s.revision=:revision AND m.in_roster=TRUE
        """;
    private static final String SELECT="""
        SELECT s.id,IF(%s,1,0) AS rosterPending,s.user_id AS userId,m.display_name AS displayName,r.code AS roleCode,s.state,s.total,s.version
        """.formatted(ReviewMembershipMapper.ROSTER_PENDING);

    public PageResult<Map<String,Object>> page(ReviewPeriodMapper.Period p,SqlScope scope,
            String role,String q,SystemChecks.Page paging) {
        var params=new HashMap<String,Object>(scope.parameters());
        params.put("month",p.month()); params.put("revision",p.revision());
        String filter=FROM+" AND ("+scope.predicate()+")";
        if (role!=null && !role.isBlank()) {
            if ("UNASSIGNED".equals(role)) filter+=" AND s.role_id IS NULL";
            else { filter+=" AND r.code=:role"; params.put("role",role); }
        }
        if (q!=null && !q.isBlank()) {
            filter+=" AND (LOCATE(:q,m.display_name)>0 OR LOCATE(:q,u.user_no)>0)";
            params.put("q",q.strip());
        }
        int count=db.sql("SELECT COUNT(*) "+filter).params(params).query(Integer.class).single();
        var rows=db.sql(SELECT+filter+" ORDER BY s.user_id LIMIT :size OFFSET :offset")
            .params(params).param("size",paging.size()).param("offset",paging.offset()).query().listOfRows();
        return new PageResult<>(rows,count,paging.number(),paging.size());
    }

    public record Score(long sheetId,String indicator,BigDecimal score) {}

    public List<Score> scores(Set<Long> ids) {
        if (ids.isEmpty()) return List.of();
        return db.sql("SELECT sheet_id,indicator,score FROM t_review_line WHERE sheet_id IN (:ids)")
            .param("ids",ids).query((rs,i)->new Score(rs.getLong(1),rs.getString(2),rs.getBigDecimal(3))).list();
    }

    public Optional<Map<String,Object>> sheet(ReviewPeriodMapper.Period p,long user) {
        return db.sql(SELECT+",s.rating,s.feedback,s.self_confirmation AS selfConfirmation,s.approval "+FROM+
            " AND s.user_id=:uid").param("month",p.month()).param("revision",p.revision()).param("uid",user)
            .query().listOfRows().stream().findFirst();
    }

    public List<Map<String,Object>> lines(long sheet) {
        return db.sql("""
            SELECT indicator,category,CAST(ordinal AS CHAR) AS number,title AS name,target,actual,
                method AS formula,weight,rule_text AS method,provider,score,status
            FROM t_review_line WHERE sheet_id=? ORDER BY ordinal
            """).param(sheet).query().listOfRows();
    }

    public Map<String,Object> totals(long sheet) {
        return db.sql("""
            SELECT COUNT(i.completed_on) AS completedCount, COUNT(*)-COUNT(i.completed_on) AS incompleteCount
            FROM t_review_task t JOIN t_review_input i ON t.input_id=i.id
            WHERE t.sheet_id=? AND i.state='INCLUDED'
            """).param(sheet).query().singleRow();
    }

    public List<String> oaWarnings(ReviewPeriodMapper.Period period) {
        return db.sql("""
            SELECT CONCAT(reason,' ',COUNT(*),' 条') AS warning
            FROM t_review_input WHERE month=? AND revision=? AND source_type<>'RD_TASK'
            AND (state='PENDING' OR (state='EXCLUDED' AND reason='缺计划日')
                 OR (state='INCLUDED' AND (reason LIKE '%预计完成日期异常%'
                    OR (planned_on IS NULL AND ?='3'))))
            GROUP BY reason ORDER BY reason
            """).params(period.month(),period.revision(),period.ruleVersion()).query(String.class).list();
    }

    public List<String> pendingReasons(long sheet,String indicator) {
        return db.sql("""
            SELECT DISTINCT CONCAT(i.source_type,' ',i.reason) AS reason
            FROM t_review_task t JOIN t_review_input i ON t.input_id=i.id
            WHERE t.sheet_id=? AND t.indicator=? AND i.state='PENDING' ORDER BY reason
            """).params(sheet,indicator).query(String.class).list();
    }

    // Only for callers with full PERFORMANCE scope. A partial count is not the scoring team size.
    int countRole(LocalDate month,String role) {
        return db.sql("""
            SELECT COUNT(*) FROM t_review_member m JOIN t_review_role r ON m.role_id=r.id
            WHERE m.month=? AND m.in_roster=TRUE AND r.code=?
            """).params(month,role).query(Integer.class).single();
    }
}
