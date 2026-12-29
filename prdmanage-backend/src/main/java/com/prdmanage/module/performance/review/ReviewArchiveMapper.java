package com.prdmanage.module.performance.review;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectScopePolicy;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.performance.PerformanceEvaluationRules;
import com.prdmanage.module.system.permission.PermissionService;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewArchiveMapper {
    static final Map<String,String> INPUTS = Map.ofEntries(
            Map.entry("t_user", "id,user_no,display_name,department_id,status,employment_status"),
            Map.entry("t_department", "id,name"),
            Map.entry("t_role", "id,role_code,status"),
            Map.entry("t_department_role", "department_id,role_id"),
            Map.entry("t_user_role", "user_id,role_id"),
            Map.entry("t_issue", "id,issue_no,title,status,proposed_on,expected_completion_date,actual_completion_date"),
            Map.entry("t_issue_participant", "issue_id,user_id,role"),
            Map.entry("t_rd_task", "id,task_no,name,status,project_id,planned_end_date,actual_end_date,create_time"),
            Map.entry("t_rd_task_participant", "task_id,user_id,role"),
            Map.entry("t_rd_project", "id,project_no,name,parent_id,archived_at"),
            Map.entry("t_performance_adjustment", "id,user_id,assessment_month,module_type,business_id,business_key,adjustment_score,description,adjusted_by,adjusted_on"),
            Map.entry("t_presales_support", "id,support_no,title,workflow_type"));
    private final JdbcClient db;
    private final ObjectScopePolicy access;
    private final PermissionService permissions;

    public ReviewArchiveMapper(JdbcClient db, ObjectScopePolicy access, PermissionService permissions) {
        this.db=db;
        this.access=access;
        this.permissions=permissions;
    }

    static String snapshot(String table) {
        return "t_review_snapshot_" + table.substring(2);
    }

    void copy(String batch) {
        for (var entry : INPUTS.entrySet()) {
            var table = entry.getKey();
            var fields = entry.getValue();
            String target = snapshot(table);
            db.sql("DELETE FROM " + target + " WHERE archive_batch=?").param(batch).update();
            db.sql("INSERT INTO " + target + " (archive_batch," + fields + ") SELECT ?," + fields
                    + " FROM " + table).param(batch).update();
        }
    }

    void verify(String batch) {
        for (var entry : INPUTS.entrySet()) {
            var table = entry.getKey();
            var conditions = new StringJoiner(" AND ");
            for (String field : entry.getValue().split(",")) {
                conditions.add("a." + field + " <=> s." + field);
            }
            String target = snapshot(table);
            boolean mismatch = db.sql("SELECT (SELECT COUNT(*) FROM " + target + " WHERE archive_batch=?)"
                    + " <> (SELECT COUNT(*) FROM " + table + ") OR EXISTS (SELECT 1 FROM " + table
                    + " a WHERE NOT EXISTS (SELECT 1 FROM " + target
                    + " s WHERE s.archive_batch=? AND " + conditions + "))")
                    .params(batch,batch).query(Boolean.class).single();
            if (mismatch) throw ReviewErrors.conflict("来源或授权已发生变化，请重新归档");
        }
    }

    List<CurrentUser> actors() {
        return db.sql("SELECT id,user_no,display_name,is_system_admin FROM t_user ORDER BY id")
                .query((rs,n)->new CurrentUser(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getBoolean(4))).list();
    }

    void permissions(String batch, LocalDate month, boolean verify) {
        for (var actor : actors()) {
            for (String module : List.of("PERFORMANCE","PERFORMANCE_ADJUSTMENT","RD_TASK","ISSUE","PRESALES_SUPPORT","RD_PROJECT")) {
                String table = switch (module) {
                    case "PERFORMANCE","PERFORMANCE_ADJUSTMENT" -> "t_user";
                    default -> "t_" + module.toLowerCase(Locale.ROOT);
                };
                var filter = table.equals("t_user")
                        ? PerformanceEvaluationRules.peopleScope(permissions,actor,module,"v")
                        : access.scope(actor,TargetType.valueOf(module),"v");
                boolean allowed = !table.equals("t_user") || permissions.hasAction(actor,module,"VIEW");
                var params = new HashMap<String,Object>();
                params.put("actor",actor.id());
                params.put("batch",batch);
                params.put("month",month);
                params.put("prefix",module + ":");
                if (allowed) params.putAll(filter.parameters());
                String visible = " FROM " + table + " v WHERE " + (allowed ? filter.predicate() : "FALSE");
                if (verify) {
                    var current = db.sql("SELECT CONCAT(:prefix,v.id)" + visible).params(params).query(String.class).set();
                    var frozen = db.sql("""
                            SELECT source_key FROM t_review_legacy_fact WHERE archive_batch=:batch
                              AND dimension='ACCESS' AND user_id=:actor AND SUBSTRING_INDEX(source_key,':',1)=:module
                            """).params(params).param("module",module).query(String.class).set();
                    if (!current.equals(frozen)) throw ReviewErrors.conflict("历史授权范围已变化，请重新归档");
                } else {
                    db.sql("""
                            INSERT INTO t_review_legacy_fact
                            (archive_batch,month,dimension,user_id,source_key,facts,ownership,scope_basis,
                             adjustments,attachment_refs,display_fields)
                            SELECT :batch,:month,'ACCESS',:actor,CONCAT(:prefix,v.id),JSON_OBJECT(),JSON_ARRAY(),
                                   JSON_OBJECT('actor',:actor,'object',v.id),JSON_ARRAY(),JSON_ARRAY(),JSON_OBJECT()
                            """ + visible).params(params).update();
                }
            }
        }
    }
}
