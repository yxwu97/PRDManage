package com.prdmanage.module.system;

import static com.prdmanage.module.system.role.RoleTypes.SYS_ADMIN;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.module.system.role.RoleTypes.RoleOption;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class SystemRoleAssignments {

    private final JdbcClient jdbc;
    private final BusinessClock clock;

    SystemRoleAssignments(JdbcClient jdbc, BusinessClock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    long id(String code) {
        return jdbc.sql("SELECT id FROM t_role WHERE role_code=:code").param("code", code).query(Long.class).single();
    }

    void setUserRoles(long user, List<Long> desired) {
        Set<Long> ids = new TreeSet<>(desired);
        replace(true, user, ids);
        synchronizeAdmin(user, ids.contains(id(SYS_ADMIN)));
    }

    void setLegacyAdmin(long user, boolean admin) {
        var role = id(SYS_ADMIN);
        var roles = current(true, user);
        if (admin) roles.add(role);
        else roles.remove(role);
        replace(true, user, roles);
        synchronizeAdmin(user, admin);
    }

    void setDepartmentRoles(long department, List<Long> desired) {
        Set<Long> ids = new TreeSet<>(desired);
        if (ids.contains(id(SYS_ADMIN))) {
            throw SystemChecks.field("roleIds", "系统管理员角色只能直接分配给用户");
        }
        replace(false, department, ids);
    }

    private void synchronizeAdmin(long user, boolean admin) {
        jdbc.sql("""
                UPDATE t_user SET is_system_admin=:admin,session_epoch=session_epoch+1
                WHERE id=:user AND is_system_admin<>:admin
                """).param("admin", admin).param("user", user).update();
    }

    private void validateAdditions(Set<Long> added) {
        if (added.isEmpty()) return;
        var enabled = jdbc.sql("""
                SELECT id FROM t_role WHERE id IN (:ids) AND status='ACTIVE' ORDER BY id FOR UPDATE
                """).param("ids", added).query(Long.class).list();
        if (enabled.size() != added.size()) throw SystemChecks.field("roleIds", "请选择有效的启用角色");
    }

    private TreeSet<Long> current(boolean user, long id) {
        return new TreeSet<>(jdbc.sql("SELECT role_id FROM " + table(user) + " WHERE " + key(user) + "=:id FOR UPDATE")
                .param("id", id).query(Long.class).list());
    }

    private void replace(boolean user, long entity, Set<Long> desired) {
        var previous = current(user, entity);
        var removed = new TreeSet<>(previous);
        removed.removeAll(desired);
        var added = new TreeSet<>(desired);
        added.removeAll(previous);
        if (removed.isEmpty() && added.isEmpty()) return;
        validateAdditions(added);
        String table = table(user);
        String key = key(user);
        var now = clock.utcDateTime();
        if (!removed.isEmpty()) jdbc.sql("DELETE FROM " + table + " WHERE " + key + "=:id AND role_id IN (:roles)")
                .param("id", entity).param("roles", removed).update();
        if (!added.isEmpty()) jdbc.sql("INSERT INTO " + table + " (" + key + ",role_id,create_time)"
                        + " SELECT :id,id,:now FROM t_role WHERE id IN (:roles) ORDER BY id")
                .param("id", entity).param("now", now).param("roles", added).update();
        removed.addAll(added);
        touchRoles(removed, now);
    }

    private void touchRoles(Collection<Long> ids, LocalDateTime now) {
        jdbc.sql("UPDATE t_role SET version=version+1,update_time=:now WHERE id IN (:ids)")
                .param("now", now).param("ids", ids).update();
    }

    private static String table(boolean user) {
        return user ? "t_user_role" : "t_department_role";
    }

    private static String key(boolean user) {
        return user ? "user_id" : "department_id";
    }

    Map<Long, List<RoleOption>> assignedRoles(boolean user, List<Long> entityIds, boolean activeOnly) {
        if (entityIds.isEmpty()) return Map.of();
        var roles = jdbc.sql("SELECT x." + key(user) + " entity_id,r.id,r.role_code,r.name,r.role_source,r.status"
                        + " FROM " + table(user) + " x JOIN t_role r ON r.id=x.role_id"
                        + " WHERE x." + key(user) + " IN (:ids)" + (activeOnly ? " AND r.status='ACTIVE'" : "")
                        + " ORDER BY r.sort_order,r.id").param("ids", entityIds).query(AssignedRole.class).list();
        return roles.stream().collect(Collectors.groupingBy(AssignedRole::entityId,
                Collectors.mapping(AssignedRole::option, Collectors.toList())));
    }

    record AssignedRole(long entityId, long id, String roleCode, String name, String roleSource, String status) {
        RoleOption option() {
            return new RoleOption(id, roleCode, name, roleSource, status);
        }
    }
}
