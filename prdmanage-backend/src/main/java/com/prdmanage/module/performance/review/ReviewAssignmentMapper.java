package com.prdmanage.module.performance.review;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewAssignmentMapper {
    private final JdbcClient db;

    public ReviewAssignmentMapper(JdbcClient db) { this.db = db; }

    public record Role(String code,String name,String department,String templateCode) {}

    public List<Role> catalog() {
        return db.sql("""
            SELECT r.code,r.name,d.name AS department,r.template_code
            FROM t_review_role r JOIN t_department d ON d.id=r.department_id
            ORDER BY r.id DESC
            """).query(Role.class).list();
    }

    public Map<Long,String> names(Set<Long> ids) {
        var names=new HashMap<Long,String>();
        db.sql("SELECT id,display_name FROM t_user WHERE id IN (:ids)").param("ids",ids)
            .query((rs,i)->names.put(rs.getLong(1),rs.getString(2))).list();
        return names;
    }

    public List<Long> lockUsers(Set<Long> ids) {
        return db.sql("SELECT id FROM t_user WHERE id IN (:ids) ORDER BY id FOR UPDATE")
                .param("ids",ids).query(Long.class).list();
    }

    record Baseline(String role,long version,long maximum,LocalDate futureMonth,String futureRole) {
        static final Baseline EMPTY=new Baseline(null,0,0,null,null);
    }

    // A scheduled cancellation is a real row. Select by date, but allocate versions across all months.
    Map<Long,Baseline> lockAssignments(Set<Long> users,LocalDate effective) {
        return db.sql("""
            SELECT user_id,effective_month,version,(SELECT code FROM t_review_role WHERE id=a.role_id) AS role_code
            FROM t_review_assignment a WHERE user_id IN (:ids)
            ORDER BY user_id,effective_month FOR UPDATE
            """).param("ids",users).query(rs->{
                var result=new HashMap<Long,Baseline>();
                while(rs.next()) {
                    long user=rs.getLong("user_id");
                    var prior=result.getOrDefault(user,Baseline.EMPTY);
                    LocalDate date=rs.getObject("effective_month",LocalDate.class);
                    String code=rs.getString("role_code");
                    long version=rs.getLong("version");
                    long max=Math.max(prior.maximum(),version);
                    boolean future=date.isAfter(effective);
                    boolean first=future && prior.futureMonth()==null;
                    result.put(user,new Baseline(future?prior.role():code,future?prior.version():version,max,
                            first?date:prior.futureMonth(),first?code:prior.futureRole()));
                }
                return result;
            });
    }

    public String roleAt(long user,LocalDate month) {
        return db.sql("""
            SELECT r.code FROM t_review_assignment a LEFT JOIN t_review_role r ON r.id=a.role_id
            WHERE user_id=? AND effective_month<=? ORDER BY effective_month DESC LIMIT 1
            """).params(user,month).query(String.class).optional().orElse(null);
    }

    public void save(long user,LocalDate effective,String role,long version,long actor) {
        db.sql("""
            INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
            VALUES (?,?,(SELECT id FROM t_review_role WHERE code=?),?,?,UTC_TIMESTAMP(3))
            ON DUPLICATE KEY UPDATE role_id=VALUES(role_id),version=VALUES(version),
                changed_by=VALUES(changed_by),changed_at=VALUES(changed_at)
            """).params(user,effective,role,version,actor).update();
    }
}
