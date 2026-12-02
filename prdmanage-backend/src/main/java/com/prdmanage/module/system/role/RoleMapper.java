package com.prdmanage.module.system.role;

import com.prdmanage.module.system.SystemChecks;
import com.prdmanage.module.system.role.RoleTypes.Role;
import com.prdmanage.module.system.role.RoleTypes.RoleFilter;
import com.prdmanage.module.system.role.RoleTypes.RoleMembers;
import com.prdmanage.module.system.role.RoleTypes.RoleOption;
import com.prdmanage.module.system.role.RoleTypes.RoleWrite;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class RoleMapper {

    private static final String FIELDS = """
            r.id,r.role_code,r.name,r.role_source,r.description,r.sort_order,r.status,r.version,r.create_time,r.update_time
            """;
    private static final String COUNTS = """
            ,
            (SELECT COUNT(*) FROM t_user_role ur WHERE ur.role_id=r.id) AS direct_user_count,
            (SELECT COUNT(*) FROM t_department_role dr WHERE dr.role_id=r.id) AS department_count
            """;
    private static final String OPTIONS = "SELECT r.id,r.role_code,r.name,r.role_source,r.status FROM t_role r ";
    private static final String FILTER = """
            WHERE (r.role_code LIKE UPPER(:pattern) ESCAPE '!' OR r.name LIKE :pattern ESCAPE '!')
              AND (:source IS NULL OR r.role_source=:source) AND (:status IS NULL OR r.status=:status)
            """;
    private static final String ORDER = " ORDER BY r.sort_order,r.id";
    private final JdbcClient jdbc;

    RoleMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Role> get(long id, boolean forUpdate) {
        String counters = forUpdate ? ",0 AS direct_user_count,0 AS department_count" : COUNTS;
        return jdbc.sql("SELECT " + FIELDS + counters + " FROM t_role r WHERE r.id=:id"
                        + (forUpdate ? " FOR UPDATE" : ""))
                .param("id", id).query(Role.class).optional();
    }

    List<RoleOption> options() {
        return jdbc.sql(OPTIONS + " WHERE r.status='ACTIVE'" + ORDER).query(RoleOption.class).list();
    }

    List<RoleOption> userDirectRoles(long id) {
        return jdbc.sql(OPTIONS + " JOIN t_user_role ur ON ur.role_id=r.id WHERE ur.user_id=:id" + ORDER)
                .param("id", id).query(RoleOption.class).list();
    }

    List<RoleOption> userInheritedRoles(long id) {
        return jdbc.sql(OPTIONS + """
                JOIN t_department_role dr ON dr.role_id=r.id JOIN t_user u ON u.department_id=dr.department_id
                WHERE u.id=:id AND r.status='ACTIVE'
                """ + ORDER).param("id", id).query(RoleOption.class).list();
    }

    List<RoleOption> departmentRoles(long id) {
        return jdbc.sql(OPTIONS + " JOIN t_department_role dr ON dr.role_id=r.id WHERE dr.department_id=:id" + ORDER)
                .param("id", id).query(RoleOption.class).list();
    }

    int count(RoleFilter filter) {
        return filtered("SELECT COUNT(*) FROM t_role r " + FILTER, filter).query(Integer.class).single();
    }

    List<Role> list(RoleFilter filter, long offset, int limit) {
        return filtered("SELECT " + FIELDS + COUNTS + " FROM t_role r " + FILTER + ORDER
                        + " LIMIT :limit OFFSET :offset", filter)
                .param("offset", offset).param("limit", limit).query(Role.class).list();
    }

    long insert(String roleCode, RoleWrite data, LocalDateTime now) {
        var keys = new GeneratedKeyHolder();
        values(jdbc.sql("""
                INSERT INTO t_role(role_code,name,role_source,description,sort_order,status,create_time,update_time)
                VALUES (:code,:name,'CUSTOM',:description,:sort,'ACTIVE',:now,:now)
                """), roleCode, data, now).update(keys, "id");
        return keys.getKey().longValue();
    }

    void update(long id, String code, RoleWrite data, LocalDateTime now) {
        values(jdbc.sql("""
                UPDATE t_role SET role_code=:code,name=:name,description=:description,sort_order=:sort,
                    update_time=:now,version=version+1 WHERE id=:id
                """), code, data, now).param("id", id).update();
    }

    void changeStatus(long id, String status, LocalDateTime now) {
        jdbc.sql("UPDATE t_role SET status=:status,update_time=:now,version=version+1 WHERE id=:id")
                .param("id", id).param("status", status).param("now", now).update();
    }

    void delete(long id) {
        jdbc.sql("DELETE FROM t_role WHERE id=:id").param("id", id).update();
    }

    boolean assigned(long id) {
        return jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM t_user_role WHERE role_id=:id)
                    OR EXISTS(SELECT 1 FROM t_department_role WHERE role_id=:id)
                """).param("id", id).query(Boolean.class).single();
    }

    RoleMembers members(Role role) {
        var departments = jdbc.sql("SELECT department_id FROM t_department_role WHERE role_id=:id ORDER BY department_id")
                .param("id", role.id()).query(Long.class).list();
        var users = jdbc.sql("SELECT user_id FROM t_user_role WHERE role_id=:id ORDER BY user_id")
                .param("id", role.id()).query(Long.class).list();
        return new RoleMembers(role.version(), departments, users);
    }

    List<Long> lockUsers(Collection<Long> ids) {
        if (ids.isEmpty()) return List.of();
        return jdbc.sql("SELECT id,status FROM t_user WHERE id IN (:ids) ORDER BY id FOR UPDATE")
                .param("ids", ids).query(AssignmentTarget.class).list().stream()
                .filter(AssignmentTarget::active).map(AssignmentTarget::id).toList();
    }

    List<Long> lockDepartments(Collection<Long> ids) {
        if (ids.isEmpty()) return List.of();
        return jdbc.sql("SELECT id,status FROM t_department WHERE id IN (:ids) ORDER BY id FOR UPDATE")
                .param("ids", ids).query(AssignmentTarget.class).list().stream()
                .filter(AssignmentTarget::active).map(AssignmentTarget::id).toList();
    }

    void saveUsers(Role role, Collection<Long> added, Collection<Long> removed, LocalDateTime now) {
        if (!removed.isEmpty()) {
            jdbc.sql("DELETE FROM t_user_role WHERE role_id=:id AND user_id IN (:users)")
                    .param("id", role.id()).param("users", removed).update();
        }
        if (!added.isEmpty()) {
            jdbc.sql("""
                    INSERT INTO t_user_role(user_id,role_id,create_time)
                    SELECT id,:role,:now FROM t_user WHERE id IN (:users) ORDER BY id
                    """).param("role", role.id()).param("now", now).param("users", added).update();
        }
        touchUsers(added, role.systemAdministrator(), true, now);
        touchUsers(removed, role.systemAdministrator(), false, now);
    }

    void saveDepartments(long role, Collection<Long> added, Collection<Long> removed, LocalDateTime now) {
        if (!removed.isEmpty()) {
            jdbc.sql("DELETE FROM t_department_role WHERE role_id=:id AND department_id IN (:departments)")
                    .param("id", role).param("departments", removed).update();
        }
        if (!added.isEmpty()) {
            jdbc.sql("""
                    INSERT INTO t_department_role(department_id,role_id,create_time)
                    SELECT id,:role,:now FROM t_department WHERE id IN (:departments) ORDER BY id
                    """).param("role", role).param("now", now).param("departments", added).update();
        }
        if (!added.isEmpty() || !removed.isEmpty()) {
            var departmentIds = new ArrayList<>(added);
            departmentIds.addAll(removed);
            jdbc.sql("UPDATE t_department SET update_time=:now,version=version+1 WHERE id IN (:ids)")
                    .param("now", now).param("ids", departmentIds).update();
        }
    }

    void touch(long id, LocalDateTime now) {
        jdbc.sql("UPDATE t_role SET update_time=:now,version=version+1 WHERE id=:id")
                .param("id", id).param("now", now).update();
    }

    private void touchUsers(Collection<Long> ids, boolean administratorRole, boolean added, LocalDateTime now) {
        if (ids.isEmpty()) return;
        var sql = "UPDATE t_user SET update_time=:now,version=version+1"
                + (administratorRole ? ",is_system_admin=:admin,session_epoch=session_epoch+1" : "")
                + " WHERE id IN (:ids)";
        var query = jdbc.sql(sql).param("ids", ids).param("now", now);
        if (administratorRole) query.param("admin", added);
        query.update();
    }

    private JdbcClient.StatementSpec filtered(String sql, RoleFilter filter) {
        return jdbc.sql(sql).param("pattern", filter.pattern()).param("source", filter.source())
                .param("status", filter.status());
    }

    private JdbcClient.StatementSpec values(JdbcClient.StatementSpec statement, String code, RoleWrite data,
                                             LocalDateTime now) {
        return statement.param("code", code).param("name", data.name().strip())
                .param("description", SystemChecks.text(data.description()))
                .param("sort", data.sortOrder() == null ? 0 : data.sortOrder()).param("now", now);
    }
    private record AssignmentTarget(long id, String status) {
        boolean active() {
            return "ACTIVE".equals(status);
        }
    }

}
