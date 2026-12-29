package com.prdmanage.module.performance.review;

import com.prdmanage.common.PageResult;
import com.prdmanage.module.system.SystemChecks;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewRoleMapper {
    private final JdbcClient db;
    public ReviewRoleMapper(JdbcClient db) { this.db=db; }

    public record EditContext(String mode,String effectiveMonth,String cutoverVersion) {
        boolean preset() { return "PRESET".equals(mode); }
    }

    public record Member(String userId,String displayName,String roleCode,String nextRoleCode,
                         String effectiveMonth,String version,String mode,String cutoverVersion,
                         String futureMonth,String futureRoleCode) {}

    public record History(String changeId,String userId,String beforeRoleCode,String afterRoleCode,
                          String effectiveMonth,boolean isPreset,String actorId,String actorName,Instant changedAt) {}

    static String month(LocalDate date) { return date==null?null:YearMonth.from(date).toString(); }

    static Member member(long user,String name,LocalDate month,String role,long version,
                         LocalDate future,String futureRole,EditContext context) {
        String next=!context.preset() && month.plusMonths(1).equals(future)?futureRole:role;
        return new Member(Long.toString(user),name,context.preset()?null:role,next,context.effectiveMonth(),
                Long.toString(version),context.mode(),context.cutoverVersion(),month(future),futureRole);
    }

    public PageResult<Member> page(LocalDate month,EditContext context,String role,String q,Long id,int page,int size) {
        var paging=SystemChecks.page(page,size);
        var params=new HashMap<String,Object>();
        params.put("m",month);
        String from="""
            FROM t_user u
            LEFT JOIN t_review_assignment a ON a.id=(SELECT id FROM t_review_assignment
                WHERE user_id=u.id AND effective_month<=:m ORDER BY effective_month DESC LIMIT 1)
            LEFT JOIN t_review_role r ON r.id=a.role_id
            WHERE 1=1
            """;
        if (id!=null) { from+=" AND u.id=:id"; params.put("id",id); }
        if (q!=null && !q.isBlank()) {
            from+=" AND (LOCATE(:q,u.display_name)>0 OR LOCATE(:q,u.user_no)>0)";
            params.put("q",q.trim());
        }
        if ("UNASSIGNED".equals(role)) from+=" AND r.code IS NULL";
        else if (role!=null && !role.isBlank()) { from+=" AND r.code=:role"; params.put("role",role); }
        int count=db.sql("SELECT COUNT(*) "+from).params(params).query(Integer.class).single();
        String sql="""
            SELECT p.id,p.display_name,p.code,p.version,f.effective_month,fr.code
            FROM (SELECT u.id,u.display_name,r.code,COALESCE(a.version,0) AS version
            """+from+"""
             ORDER BY u.id LIMIT :size OFFSET :offset) p
            LEFT JOIN t_review_assignment f ON f.id=(SELECT id FROM t_review_assignment
                WHERE user_id=p.id AND effective_month>:m ORDER BY effective_month LIMIT 1)
            LEFT JOIN t_review_role fr ON fr.id=f.role_id
            ORDER BY p.id
            """;
        var users=db.sql(sql).params(params).param("size",size).param("offset",paging.offset())
            .query((rs,i)->member(rs.getLong(1),rs.getString(2),month,rs.getString(3),rs.getLong(4),
                    rs.getObject(5,LocalDate.class),rs.getString(6),context)).list();
        return new PageResult<>(users,count,page,size);
    }

    void append(long user,LocalDate effective,String before,String requestId,boolean preset) {
        int inserted=db.sql("""
            INSERT INTO t_review_role_change(user_id,effective_month,before_role_id,after_role_id,assignment_id,
                assignment_version,actor_id,request_id,changed_at,is_preset)
            SELECT user_id,effective_month,(SELECT id FROM t_review_role WHERE code=?),role_id,id,
                version,changed_by,?,changed_at,?
            FROM t_review_assignment WHERE user_id=? AND effective_month=?
            """).params(before,requestId,preset,user,effective).update();
        if(inserted!=1) throw ReviewErrors.conflict("未取得本次角色分配，请刷新后重试");
    }

    PageResult<History> history(long user,LocalDate month,int page,int size) {
        var paging=SystemChecks.page(page,size);
        var params=new HashMap<String,Object>();
        params.put("user",user);
        // An undated preset uses a storage month only. The original receipt retains the actual decision.
        String where="""
            LEFT JOIN t_review_write_request w ON c.is_preset AND w.actor_id=c.actor_id
                AND w.action='ROLE_ASSIGN' AND w.target_key='members' AND w.request_id=c.request_id
            WHERE c.user_id=:user
            """;
        String effective="IF(c.is_preset AND JSON_TYPE(JSON_EXTRACT(w.result_ref,'$[0].month'))='NULL',NULL,c.effective_month)";
        if (month!=null) {
            where+=" AND "+effective+"=:month";
            params.put("month",month);
        }
        int total=db.sql("SELECT COUNT(*) FROM t_review_role_change c "+where).params(params).query(Integer.class).single();
        var rows=db.sql("""
            SELECT c.id,c.user_id,b.code,a.code,%s,c.is_preset,c.actor_id,u.display_name,c.changed_at
            FROM t_review_role_change c JOIN t_user u ON u.id=c.actor_id
            LEFT JOIN t_review_role b ON b.id=c.before_role_id
            LEFT JOIN t_review_role a ON a.id=c.after_role_id
            """.formatted(effective)+where+" ORDER BY c.changed_at DESC,c.id DESC LIMIT :size OFFSET :offset")
            .params(params).param("size",size).param("offset",paging.offset())
            .query((rs,i)->new History(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4),
                    month(rs.getObject(5,LocalDate.class)),rs.getBoolean(6),rs.getString(7),rs.getString(8),
                    rs.getObject(9,LocalDateTime.class).toInstant(ZoneOffset.UTC))).list();
        return new PageResult<>(rows,total,page,size);
    }
}
