package com.prdmanage.module.performance.review;

import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.access.TargetType;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewAccessMapper {
    private final JdbcClient db;

    public ReviewAccessMapper(JdbcClient db) { this.db = db; }

    public String databaseName() {
        return db.sql("SELECT DATABASE()").query(String.class).single();
    }

    // Resolve the last row before looking at role_id. A cancellation must not reuse an older role.
    static final String EFFECTIVE_ROLE = """
            (SELECT ra.role_id FROM t_review_assignment ra
             WHERE ra.user_id=u.id AND ra.effective_month<=:dutyMonth
             ORDER BY ra.effective_month DESC LIMIT 1)
            """;

    java.util.List<String> authorizedRoster(LocalDate month,SqlScope scope,boolean checkAssignment) {
        var params=new HashMap<String,Object>(scope.parameters());
        if (checkAssignment) params.put("dutyMonth",month);
        return db.sql("""
            SELECT CONCAT(u.id,':',COALESCE(s.role_id,0),':',COALESCE(%s,0))
            FROM t_review_period p JOIN t_review_sheet s ON s.month=p.month AND s.revision=p.revision
            JOIN t_review_member m ON m.month=s.month AND m.user_id=s.user_id AND m.in_roster=1
            JOIN t_user u ON u.id=s.user_id WHERE p.month=:stampMonth AND (
            """.formatted(checkAssignment ? EFFECTIVE_ROLE : "s.role_id")
                + scope.predicate()+") ORDER BY u.id").params(params).param("stampMonth",month)
                .query(String.class).list();
    }

    boolean emptyRoster(LocalDate month) {
        return !db.sql("SELECT EXISTS(SELECT 1 FROM t_review_member WHERE month=? AND in_roster=1)")
                .param(month).query(Boolean.class).single();
    }

    // Check original-object access independently of the duty grant. Use stable business
    // keys, including prior source rows still reachable from adjustment history.
    java.util.List<String> authorizedSources(LocalDate month,SqlScope scope,long throughRevision) {
        return db.sql("""
            SELECT DISTINCT CONCAT(i.source_type,':',HEX(i.source_key)) AS object_key
            FROM t_review_input i
            """ + FACT + """
            WHERE i.month=:stampMonth AND i.revision<=:throughRevision AND (
            """ + scope.predicate()+") ORDER BY object_key")
                .params(scope.parameters()).param("stampMonth",month).param("throughRevision",throughRevision)
                .query(String.class).list();
    }

    public boolean includes(long id, SqlScope scope) {
        return db.sql("SELECT u.id FROM t_user u WHERE u.id=:uid AND (" + scope.predicate()+")")
                .params(scope.parameters()).param("uid",id).query(Long.class).optional().isPresent();
    }

    record TargetRole(String code,String ruleVersion) {}

    TargetRole targetRole(LocalDate month,long revision,long user,SqlScope people) {
        // A replay may legitimately reference an older revision. Its target must still be in
        // the published roster. Check visibility before distinguishing stale and missing.
        var row=db.sql("""
                SELECT r.code,p.rule_version,original.id AS requested_id
                FROM t_review_period p JOIN t_review_sheet s ON s.month=p.month AND s.revision=p.revision
                JOIN t_review_member m ON m.month=s.month AND m.user_id=s.user_id AND m.in_roster=1
                JOIN t_user u ON u.id=s.user_id
                LEFT JOIN t_review_role r ON r.id=s.role_id
                LEFT JOIN t_review_sheet original ON original.month=s.month AND original.user_id=s.user_id
                    AND original.revision=:revision
                WHERE s.month=:month AND s.user_id=:user AND (
                """ + people.predicate() + ")").params(people.parameters())
                .param("month",month).param("revision",revision).param("user",user)
                .query().listOfRows().stream().findFirst().orElseThrow(ReviewErrors::missing);
        if (row.get("requested_id")==null) throw ReviewErrors.conflict("月表版本已过期，请刷新");
        return new TargetRole((String)row.get("code"),(String)row.get("rule_version"));
    }

    static final String FACT = """
            LEFT JOIN t_review_oa_fact f ON f.id=i.fact_id AND f.workflow_type=i.source_type AND f.danh=i.source_key
            """;

    // Aliases i and f identify the immutable input and its corresponding OA fact in every path.
    static SqlScope sources(Map<TargetType,SqlScope> scopes, boolean fullSupport, boolean fullRd) {
        var params = new HashMap<String,Object>();
        String rd = fullRd ? "1=1" : visible(scopes.get(TargetType.RD_TASK),"t_rd_task rd",
                "rd.id=CAST(i.source_key AS UNSIGNED) AND CAST(rd.id AS CHAR)=i.source_key",params);
        String issue = fullSupport ? "1=1" : visible(scopes.get(TargetType.ISSUE),"t_issue iss","iss.id=f.source_id",params);
        String support = fullSupport ? "1=1" : visible(scopes.get(TargetType.PRESALES_SUPPORT),
                "t_presales_support ps","ps.id=f.source_id",params);
        return new SqlScope("""
                ((i.source_type='RD_TASK' AND %s) OR (i.source_type='BSCM04' AND %s)
                 OR (i.source_type IN ('COM04','SER01','BSAL05','SER02') AND %s))
                """.formatted(rd,issue,support),params);
    }

    private static String visible(SqlScope scope,String table,String link,Map<String,Object> params) {
        if (scope==null) return "1=0";
        params.putAll(scope.parameters());
        return "EXISTS (SELECT 1 FROM "+table+" WHERE "+link+" AND ("+scope.predicate()+"))";
    }

    boolean source(LocalDate month,long revision,long user,String indicator,long inputId,SqlScope sources) {
        return db.sql("""
                SELECT i.id FROM t_review_sheet s JOIN t_user u ON u.id=s.user_id
                JOIN t_review_task t ON t.sheet_id=s.id
                JOIN t_review_input i ON i.id=t.input_id AND i.month=s.month AND i.revision=s.revision
                """ + FACT + """
                WHERE s.month=:month AND s.revision=:revision AND s.user_id=:user AND t.indicator=:indicator
                  AND i.id=:input AND i.state='INCLUDED' AND i.overdue_days>0 AND
                """ + sources.predicate()).params(sources.parameters()).param("month",month)
                .param("revision",revision).param("user",user).param("indicator",indicator)
                .param("input",inputId).query(Long.class).optional().isPresent();
    }
}
