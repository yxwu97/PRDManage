package com.prdmanage.module.system;

import com.prdmanage.common.PageResult;
import com.prdmanage.module.system.role.RoleTypes.RoleOption;
import com.prdmanage.module.system.SystemDtos.Department;
import com.prdmanage.module.system.SystemDtos.DepartmentWrite;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class DepartmentMapper {

    private static final String FIELDS = """
            d.id,d.parent_id,d.dept_no,d.name,d.leader_id,d.status,d.description,d.sort_order,d.version,d.create_time,d.update_time,
              (SELECT COUNT(*) FROM t_user u WHERE u.department_id=d.id) member_count
            """;
    private static final String FILTER = """
            FROM t_department d
            WHERE (dept_no LIKE UPPER(:pattern) ESCAPE '!' OR name LIKE :pattern ESCAPE '!')
                AND (:status IS NULL OR status=:status)
                AND (:roleId IS NULL OR EXISTS(
                    SELECT 1 FROM t_department_role r WHERE r.department_id=d.id AND r.role_id=:roleId))
            """;
    private final JdbcClient jdbc;

    DepartmentMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<DepartmentRow> get(long id) {
        return jdbc.sql("SELECT " + FIELDS + " FROM t_department d WHERE d.id=:id")
                .param("id", id).query(DepartmentRow.class).optional();
    }

    Optional<DepartmentRow> lock(long id) {
        return jdbc.sql("SELECT " + FIELDS + " FROM t_department d WHERE d.id=:id FOR UPDATE")
                .param("id", id).query(DepartmentRow.class).optional();
    }

    void lockTree() {
        jdbc.sql("SELECT tree_key FROM t_tree_guard WHERE tree_key='DEPARTMENT' FOR UPDATE")
                .query(String.class).single();
    }

    boolean isEnabledUser(long userId) {
        return jdbc.sql("SELECT EXISTS(SELECT 1 FROM t_user WHERE id=:id AND status='ACTIVE')")
                .param("id", userId).query(Boolean.class).single();
    }

    List<DepartmentRow> treeNodes() {
        return jdbc.sql("SELECT " + FIELDS + " FROM t_department d ORDER BY sort_order,id")
                .query(DepartmentRow.class).list();
    }

    PageResult<DepartmentRow> list(String pattern, String status, Long roleId, SystemChecks.Page page) {
        int total = jdbc.sql("SELECT COUNT(*) " + FILTER).param("pattern", pattern).param("status", status).param("roleId", roleId)
                .query(Integer.class).single();
        var rows = jdbc.sql("SELECT " + FIELDS + FILTER + "ORDER BY sort_order,id LIMIT :size OFFSET :start")
                .param("pattern", pattern).param("status", status).param("roleId", roleId).param("size", page.size())
                .param("start", page.offset()).query(DepartmentRow.class).list();
        return new PageResult<>(rows, total, page.number(), page.size());
    }

    long insert(DepartmentWrite data, LocalDateTime now) {
        var keys = new GeneratedKeyHolder();
        values(jdbc.sql("""
                INSERT INTO t_department(parent_id,dept_no,name,leader_id,status,description,sort_order,
                    create_time,update_time) VALUES (:parent,:number,:name,:leader,:status,:description,:sort,:now,:now)
                """), data, now).update(keys, "id");
        return keys.getKey().longValue();
    }

    void update(long id, DepartmentWrite data, LocalDateTime now) {
        values(jdbc.sql("""
                UPDATE t_department SET parent_id=:parent,dept_no=:number,name=:name,leader_id=:leader,
                    status=:status,description=:description,sort_order=:sort,update_time=:now,version=version+1
                WHERE id=:id
                """), data, now).param("id", id).update();
    }

    void touch(long id, LocalDateTime now) {
        jdbc.sql("UPDATE t_department SET update_time=:now,version=version+1 WHERE id=:id")
                .param("id", id).param("now", now).update();
    }

    record DepartmentRow(long id, Long parentId, String deptNo, String name, Long leaderId, String status,
                         String description, int sortOrder, long version, LocalDateTime createTime,
                         LocalDateTime updateTime, int memberCount) {
        Department view(List<RoleOption> roles) {
            return new Department(id, parentId, deptNo, name, leaderId, status, description, sortOrder,
                    version, createTime, updateTime, roles, memberCount);
        }
    }

    void move(long id, Long parentId, LocalDateTime now) {
        jdbc.sql("""
                UPDATE t_department SET parent_id=:parent,update_time=:now,version=version+1 WHERE id=:id
                """).param("id", id).param("parent", parentId).param("now", now).update();
    }

    private JdbcClient.StatementSpec values(JdbcClient.StatementSpec statement, DepartmentWrite data,
                                            LocalDateTime now) {
        return statement.param("parent", data.parentId()).param("number", SystemChecks.code(data.deptNo(), "deptNo"))
                .param("name", data.name().strip()).param("leader", data.leaderId())
                .param("status", SystemChecks.status(data.status()))
                .param("description", SystemChecks.text(data.description()))
                .param("sort", data.sortOrder() == null ? 0 : data.sortOrder()).param("now", now);
    }
}
