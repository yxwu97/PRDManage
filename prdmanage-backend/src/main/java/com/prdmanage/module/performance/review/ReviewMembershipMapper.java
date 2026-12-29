package com.prdmanage.module.performance.review;

import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.system.SystemChecks;
import java.util.HashMap;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewMembershipMapper {
    private final JdbcClient db;

    public ReviewMembershipMapper(JdbcClient db) { this.db = db; }

    public boolean exists(LocalDate month) {
        // A published empty month is a real snapshot, not a missing first calculation.
        return db.sql("""
            SELECT EXISTS(SELECT 1 FROM t_review_period WHERE month=? AND revision>0)
                OR EXISTS(SELECT 1 FROM t_review_member WHERE month=?)
            """).params(month,month).query(Boolean.class).single();
    }

    // The same roster predicate feeds preview count, page, person and first publication.
    // Keep current u for the caller's access scope. Never infer a past department for scoring.
    private static final String ROSTER = """
        FROM t_user u
        LEFT JOIN t_review_roster_history h ON h.user_id=u.id AND h.effective_month=(
            SELECT MAX(hh.effective_month) FROM t_review_roster_history hh
            WHERE hh.user_id=u.id AND hh.effective_month<=:month)
        LEFT JOIN t_review_assignment a ON a.id=(SELECT id FROM t_review_assignment
            WHERE user_id=u.id AND effective_month<=:month ORDER BY effective_month DESC LIMIT 1)
        LEFT JOIN t_review_role r ON r.id=a.role_id
        WHERE (a.role_id IS NOT NULL OR (
            (h.user_id IS NOT NULL OR u.create_time<:start)
            AND (IF(h.user_id IS NULL,u.employment_status,h.employment_status)='IN_SERVICE'
                OR IF(h.user_id IS NULL,u.departure_date,h.departure_date)>=:month)
            AND COALESCE(IF(h.user_id IS NULL,u.hire_date,h.hire_date),:month)<=:month
            AND COALESCE(h.department_id,u.department_id) IN (SELECT department_id FROM t_review_role)
            AND COALESCE(h.is_system_admin,u.is_system_admin)=0))
        """;
    private static final String VERIFIED = "COALESCE(h.verified,u.update_time<:start)";

    // Unverified HR data alone never blocked someone admitted by role. Keep the separate
    // issue once a published sheet had to rely on the unassigned employee's HR eligibility.
    static final String ROSTER_PENDING = """
        (m.roster_verified=FALSE AND (s.role_id IS NULL OR EXISTS (
            SELECT 1 FROM t_review_sheet prior WHERE prior.month=s.month AND prior.user_id=s.user_id
            AND prior.revision<s.revision AND prior.role_id IS NULL)))
        """;

    private Map<String,Object> params(LocalDate month) {
        Map<String,Object> params=new HashMap<>();
        params.put("month",month);
        params.put("start",ReviewOaFactMapper.limit(month.minusDays(1)));
        return params;
    }

    public Map<Long,String> target(LocalDate month) {
        var roles=new LinkedHashMap<Long,String>();
        db.sql("SELECT u.id,r.code "+ROSTER+" ORDER BY u.id").params(params(month))
                .query((rs,i)->{roles.put(rs.getLong(1),rs.getString(2));return i;}).list();
        return roles;
    }

    // Retain removed rows for historical sheet/adjustment FKs. Never replace the original HR snapshot.
    void synchronize(LocalDate month) {
        db.sql("UPDATE t_review_member SET in_roster=FALSE WHERE month=? AND in_roster=TRUE")
                .param(month).update();
        db.sql("""
            INSERT INTO t_review_member(month,user_id,role_id,department_id,display_name,scope_kind,
                assignment_id,roster_verified)
            SELECT :month,u.id,a.role_id,IF(%1$s,COALESCE(h.department_id,u.department_id),NULL),
                COALESCE(h.display_name,u.display_name),IF(r.code LIKE '%%LEAD','GROUP','SELF'),a.id,%1$s
            """.formatted(VERIFIED)+ROSTER+"""
            ON DUPLICATE KEY UPDATE role_id=VALUES(role_id),assignment_id=VALUES(assignment_id),
                scope_kind=VALUES(scope_kind),in_roster=TRUE
            """).params(params(month)).update();
    }

    public record Candidate(String userId,String displayName,String roleCode,String version,boolean verified) {}

    public PageResult<Candidate> preview(LocalDate month,SqlScope scope,String role,String q,Long id,
                                         SystemChecks.Page paging) {
        var args=params(month);
        args.putAll(scope.parameters());
        String from=ROSTER+" AND ("+scope.predicate()+")";
        if (id!=null) { from+=" AND u.id=:id"; args.put("id",id); }
        if (q!=null && !q.isBlank()) {
            from+=" AND (LOCATE(:q,COALESCE(h.display_name,u.display_name))>0 OR LOCATE(:q,u.user_no)>0)";
            args.put("q",q.strip());
        }
        if (role!=null && !role.isBlank()) {
            if ("UNASSIGNED".equals(role)) from+=" AND a.role_id IS NULL";
            else { from+=" AND r.code=:role"; args.put("role",role); }
        }
        int count=db.sql("SELECT COUNT(*) "+from).params(args).query(Integer.class).single();
        var rows=db.sql("SELECT u.id,COALESCE(h.display_name,u.display_name),r.code,COALESCE(a.version,0),"
                    +VERIFIED+" "+from+" ORDER BY u.id LIMIT :size OFFSET :offset")
                .params(args).param("size",paging.size()).param("offset",paging.offset())
                .query((rs,i)->new Candidate(rs.getString(1),rs.getString(2),rs.getString(3),
                    rs.getString(4),rs.getBoolean(5))).list();
        return new PageResult<>(rows,count,paging.number(),paging.size());
    }

    public Map<Long,String> roles(LocalDate month) {
        var roles=new LinkedHashMap<Long,String>();
        db.sql("""
            SELECT user_id,code FROM t_review_member m LEFT JOIN t_review_role r ON r.id=m.role_id
            WHERE m.month=? AND m.in_roster=TRUE ORDER BY user_id
            """).param(month).query((rs,i)->{roles.put(rs.getLong(1),rs.getString(2));return i;}).list();
        return roles;
    }
}
