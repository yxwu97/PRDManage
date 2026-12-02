package com.prdmanage.module.system.permission;

import com.prdmanage.module.system.role.RoleTypes.RoleOption;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class PermissionMapper {

    private static final String EFFECTIVE_ROLES = """
            WITH effective_roles AS (
                SELECT ur.role_id FROM t_user_role ur WHERE ur.user_id=:userId
                UNION
                SELECT dr.role_id FROM t_department_role dr
                JOIN t_user u ON u.department_id=dr.department_id WHERE u.id=:userId
            )
            """;
    private static final String GRANT_FIELDS = """
            SELECT r.id AS role_id,r.role_code,r.name AS role_name,r.role_source,r.status,
                   p.module_code,p.permission_kind,p.permission_code,s.scope_code
            """;
    private static final String GRANT_JOINS = """
            LEFT JOIN t_role_permission p ON p.role_id=r.id
            LEFT JOIN t_role_data_scope s ON s.role_id=p.role_id AND s.module_code=p.module_code
            """;
    private static final String ACTIVE_ROLES = "r.status='ACTIVE' AND r.role_code <> 'SYS_ADMIN'";
    private static final String ROLE_FIELDS = "SELECT id,role_code,name,role_source,status FROM t_role ";
    private final JdbcClient jdbc;

    PermissionMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Grant> effectiveGrants(long userId, boolean includeAdministrator) {
        return jdbc.sql(EFFECTIVE_ROLES + GRANT_FIELDS
                        + "FROM effective_roles e JOIN t_role r ON r.id=e.role_id " + GRANT_JOINS
                        + "WHERE r.status='ACTIVE' AND (:includeAdmin OR r.role_code <> 'SYS_ADMIN') "
                        + "ORDER BY r.sort_order,r.id,p.module_code,p.permission_kind,p.permission_code")
                .param("userId", userId).param("includeAdmin", includeAdministrator).query(Grant.class).list();
    }

    boolean hasAction(long userId, String moduleCode, String action) {
        return jdbc.sql(EFFECTIVE_ROLES + """
                SELECT EXISTS(SELECT 1 FROM effective_roles e
                JOIN t_role r ON r.id=e.role_id
                JOIN t_role_permission p ON p.role_id=r.id
                WHERE %s AND p.module_code=:module AND p.permission_kind='ACTION' AND p.permission_code=:action)
                """.formatted(ACTIVE_ROLES)).param("userId", userId).param("module", moduleCode)
                .param("action", action).query(Boolean.class).single();
    }

    List<String> scopeOptions(long userId, String moduleCode) {
        return jdbc.sql(EFFECTIVE_ROLES + """
                SELECT DISTINCT s.scope_code FROM effective_roles e JOIN t_role r ON r.id=e.role_id
                JOIN t_role_permission p ON p.role_id=r.id
                JOIN t_role_data_scope s ON s.role_id=r.id AND s.module_code=p.module_code
                WHERE %s AND p.module_code=:module AND p.permission_kind='ACTION' AND p.permission_code='VIEW'
                """.formatted(ACTIVE_ROLES)).param("userId", userId).param("module", moduleCode)
                .query(String.class).list();
    }

    List<Long> departmentIds(long userId, boolean includeChildren) {
        String sql = includeChildren ? """
                WITH RECURSIVE visible_departments (id) AS (
                    SELECT department_id FROM t_user WHERE id=:userId
                    UNION ALL
                    SELECT d.id FROM t_department d JOIN visible_departments v ON d.parent_id=v.id
                )
                SELECT id FROM visible_departments ORDER BY id
                """ : "SELECT department_id FROM t_user WHERE id=:userId";
        return jdbc.sql(sql).param("userId", userId).query(Long.class).list();
    }

    int countRoles() {
        return jdbc.sql("SELECT COUNT(*) FROM t_role").query(Integer.class).single();
    }

    List<RoleOption> roles(long offset, int limit) {
        return jdbc.sql(ROLE_FIELDS + "ORDER BY sort_order,id LIMIT :limit OFFSET :offset")
                .param("offset", offset).param("limit", limit).query(RoleOption.class).list();
    }

    Optional<RoleOption> role(long roleId, boolean forUpdate) {
        return jdbc.sql(ROLE_FIELDS + "WHERE id=:id" + (forUpdate ? " FOR UPDATE" : ""))
                .param("id", roleId).query(RoleOption.class).optional();
    }

    List<Grant> grants(Collection<Long> roleIds, String moduleCode) {
        if (roleIds.isEmpty()) return List.of();
        return jdbc.sql(GRANT_FIELDS + "FROM t_role r " + GRANT_JOINS
                        + "WHERE r.id IN (:ids) AND (:module IS NULL OR p.module_code=:module)")
                .param("ids", roleIds).param("module", moduleCode).query(Grant.class).list();
    }

    void save(long roleId, String code, boolean menu, List<String> actions, String scopeCode, LocalDateTime now) {
        module(jdbc.sql("DELETE FROM t_role_permission WHERE role_id=:id AND module_code=:module"), roleId, code).update();
        if (menu) insertPermission(roleId, code, "MENU", "VISIBLE", now);
        for (String action : actions) insertPermission(roleId, code, "ACTION", action, now);
        if (actions.contains("VIEW")) {
            module(jdbc.sql("""
                    INSERT INTO t_role_data_scope(role_id,module_code,scope_code,create_time,update_time)
                    VALUES (:id,:module,:scope,:now,:now)
                    ON DUPLICATE KEY UPDATE scope_code=:scope,update_time=:now,version=version+1
                    """), roleId, code).param("scope", scopeCode).param("now", now).update();
        } else {
            module(jdbc.sql("DELETE FROM t_role_data_scope WHERE role_id=:id AND module_code=:module"), roleId, code)
                    .update();
        }
    }

    private void insertPermission(long id, String module, String kind, String permission, LocalDateTime now) {
        module(jdbc.sql("""
                INSERT INTO t_role_permission(role_id,module_code,permission_kind,permission_code,create_time)
                VALUES (:id,:module,:kind,:permission,:now)
                """), id, module).param("kind", kind).param("permission", permission).param("now", now).update();
    }

    private static JdbcClient.StatementSpec module(JdbcClient.StatementSpec sql, long id, String code) {
        return sql.param("id", id).param("module", code);
    }

    record Grant(long roleId, String roleCode, String roleName, String roleSource, String status,
                 String moduleCode, String permissionKind, String permissionCode, String scopeCode) {
        RoleOption role() {
            return new RoleOption(roleId, roleCode, roleName, roleSource, status);
        }

        boolean menuVisible() {
            return "MENU".equals(permissionKind) && "VISIBLE".equals(permissionCode);
        }

        boolean action(String code) {
            return "ACTION".equals(permissionKind) && code.equals(permissionCode);
        }
    }
}
