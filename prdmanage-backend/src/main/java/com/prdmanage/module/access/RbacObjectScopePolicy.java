package com.prdmanage.module.access;

import static com.prdmanage.module.system.permission.PermissionCatalog.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.system.permission.PermissionService;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class RbacObjectScopePolicy implements ObjectScopePolicy {
    private static final SqlScope ALLOW = new SqlScope("1 = 1", Map.of());
    private static final SqlScope DENY = new SqlScope("1 = 0", Map.of());
    private final PermissionService permissions;
    private final JdbcClient jdbc;

    RbacObjectScopePolicy(PermissionService permissions, JdbcClient jdbc) {
        this.permissions = permissions;
        this.jdbc = jdbc;
    }

    @Override
    public boolean mayRead(CurrentUser actor, ObjectKey target) {
        if (actor != null && actor.systemAdmin() && target.targetType()!=TargetType.PERFORMANCE_ADJUSTMENT) return true;
        var scope = scope(actor, target.targetType(), "object_row");
        if (scope.equals(DENY)) return false;
        String sql = "SELECT EXISTS(SELECT 1 FROM " + table(target.targetType())
                + " object_row WHERE object_row.id=:objectId AND (" + scope.predicate() + "))";
        return jdbc.sql(sql).param("objectId", target.targetId()).params(scope.parameters()).query(Boolean.class).single();
    }

    @Override
    public SqlScope scope(CurrentUser actor, TargetType type, String alias) {
        var current = liveScope(actor,type,alias);
        if (type!=TargetType.PERFORMANCE_ADJUSTMENT || current.equals(DENY)) return current;
        // Comments, attachment downloads and collaborative lists share the same historical boundary.
        if (!alias.matches("[a-zA-Z][a-zA-Z0-9_]*")) throw new IllegalArgumentException("无效的 SQL 表别名");
        String key = alias+"LegacyViewer";
        var params = new java.util.HashMap<String,Object>(current.parameters());
        params.put(key,actor.id());
        return new SqlScope("(" + current.predicate() + ") AND NOT EXISTS ("
                + "SELECT 1 FROM t_review_cutover cut WHERE cut.state='ACTIVE' AND NOT EXISTS ("
                + "SELECT 1 FROM t_review_legacy_fact f WHERE f.archive_batch=cut.archive_batch "
                + "AND f.dimension='ACCESS' AND f.user_id=:" + key
                + " AND f.source_key=CONCAT('PERFORMANCE_ADJUSTMENT:'," + alias + ".user_id)))",params);
    }

    private SqlScope liveScope(CurrentUser actor, TargetType type, String alias) {
        if (actor == null) return DENY;
        if (actor.systemAdmin()) return ALLOW;
        if (!alias.matches("[a-zA-Z][a-zA-Z0-9_]*")) throw new IllegalArgumentException("无效的 SQL 表别名");
        if (type == TargetType.PERFORMANCE_ADJUSTMENT && !permissions.hasAction(actor, type.name(), "VIEW")) return DENY;
        String scope = permissions.effectiveScope(actor, type.name());
        if (scope == null) return DENY;
        if (ALL.equals(scope)) return ALLOW;
        String arg = alias + "RbacActor";
        if (SELF.equals(scope) || PARTICIPATED.equals(scope)) {
            return new SqlScope(predicate(type, alias, "u.id=:" + arg, PARTICIPATED.equals(scope), false),
                    Map.of(arg, actor.id()));
        }
        if (!DEPT_ONLY.equals(scope) && !DEPT_AND_SUB.equals(scope)) return DENY;
        var departments = permissions.accessibleDepartmentIds(actor.id(), scope);
        if (departments.isEmpty()) return DENY;
        arg = alias + "RbacDepts";
        return new SqlScope(predicate(type, alias, "u.department_id IN (:" + arg + ")", false, true),
                Map.of(arg, departments));
    }

    private static String predicate(TargetType type, String a, String user, boolean participated, boolean department) {
        return switch (type) {
            case ISSUE, PRESALES_SUPPORT -> ticket(type, a, user, participated);
            case RD_PROJECT -> either(person(a + ".manager_id", user),
                    participated || department ? projectMember(a + ".id", user) : null);
            case RD_TASK -> rdTask(a, user, participated, department);
            case INTEGRATION_PROJECT -> either(person(a + ".manager_id", user), participated || department
                    ? "EXISTS (SELECT 1 FROM t_integration_task rbac_task JOIN t_user u ON u.id=rbac_task.owner_id"
                        + " WHERE rbac_task.project_id=" + a + ".id AND " + user + ")" : null);
            case INTEGRATION_TASK -> either(person(a + ".owner_id", user), participated || department
                    ? projectManager("t_integration_project", a, user) : null);
            case HARDWARE_PRODUCT, SOFTWARE_PRODUCT, DEVICE_MODEL -> either(person(a + ".maintainer_id", user),
                    department ? a + ".maintainer_id IS NULL" : null);
            case PERFORMANCE_ADJUSTMENT -> person(a + ".user_id", user);
        };
    }

    private static String ticket(TargetType type, String a, String user, boolean participated) {
        var owner = participant(table(type), type == TargetType.ISSUE ? "issue_id" : "support_id", a, user, !participated);
        String actors = type == TargetType.PRESALES_SUPPORT
                ? "CASE WHEN " + a + ".proposer_missing THEN NULL ELSE " + a + ".proposed_by END"
                : a + ".proposed_by";
        if (participated) actors += "," + a + ".assigned_by," + a + ".resolved_by," + a + ".closed_by";
        return either("EXISTS (SELECT 1 FROM t_user u WHERE u.id IN (" + actors + ") AND " + user + ")", owner);
    }

    private static String rdTask(String a, String user, boolean participated, boolean department) {
        var taskMember = participant("t_rd_task", "task_id", a, user, !participated);
        var manager = participated || department ? projectManager("t_rd_project", a, user) : null;
        return either(either(taskMember, manager), participated ? projectMember(a + ".project_id", user) : null);
    }

    private static String person(String id, String user) {
        return "EXISTS (SELECT 1 FROM t_user u WHERE u.id=" + id + " AND " + user + ")";
    }

    private static String participant(String table, String key, String a, String user, boolean ownerOnly) {
        return "EXISTS (SELECT 1 FROM " + table + "_participant rbac_member JOIN t_user u ON u.id=rbac_member.user_id"
                + " WHERE rbac_member." + key + "=" + a + ".id"
                + (ownerOnly ? " AND rbac_member.role='OWNER'" : "") + " AND " + user + ")";
    }

    private static String projectMember(String projectId, String user) {
        return "EXISTS (SELECT 1 FROM t_rd_project_member rbac_project_member"
                + " JOIN t_user u ON u.id=rbac_project_member.user_id"
                + " WHERE rbac_project_member.project_id=" + projectId + " AND " + user + ")";
    }

    private static String projectManager(String table, String a, String user) {
        return "EXISTS (SELECT 1 FROM " + table + " rbac_project JOIN t_user u ON u.id=rbac_project.manager_id"
                + " WHERE rbac_project.id=" + a + ".project_id AND " + user + ")";
    }

    private static String either(String first, String second) {
        return second == null ? first : "(" + first + " OR " + second + ")";
    }

    private static String table(TargetType type) {
        return switch (type) {
            case RD_PROJECT -> "t_rd_project";
            case RD_TASK -> "t_rd_task";
            case ISSUE -> "t_issue";
            case PRESALES_SUPPORT -> "t_presales_support";
            case INTEGRATION_PROJECT -> "t_integration_project";
            case INTEGRATION_TASK -> "t_integration_task";
            case HARDWARE_PRODUCT -> "t_product";
            case SOFTWARE_PRODUCT -> "t_software_product";
            case DEVICE_MODEL -> "t_device_model";
            case PERFORMANCE_ADJUSTMENT -> "t_performance_adjustment";
        };
    }
}
