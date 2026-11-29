package com.prdmanage.module.system;

import com.prdmanage.common.PageResult;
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
            id,parent_id,dept_no,name,leader_id,status,description,sort_order,version,create_time,update_time
            """;
    private static final String FILTER = """
            FROM t_department
            WHERE (dept_no LIKE UPPER(:pattern) ESCAPE '!' OR name LIKE :pattern ESCAPE '!')
                AND (:status IS NULL OR status=:status)
            """;
    private final JdbcClient jdbc;

    DepartmentMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Department> get(long id) {
        return jdbc.sql("SELECT " + FIELDS + " FROM t_department WHERE id=:id")
                .param("id", id).query(Department.class).optional();
    }

    Optional<Department> lock(long id) {
        return jdbc.sql("SELECT " + FIELDS + " FROM t_department WHERE id=:id FOR UPDATE")
                .param("id", id).query(Department.class).optional();
    }

    void lockTree() {
        jdbc.sql("SELECT tree_key FROM t_tree_guard WHERE tree_key='DEPARTMENT' FOR UPDATE")
                .query(String.class).single();
    }

    boolean isEnabledUser(long userId) {
        return jdbc.sql("SELECT EXISTS(SELECT 1 FROM t_user WHERE id=:id AND status='ACTIVE')")
                .param("id", userId).query(Boolean.class).single();
    }

    List<Department> treeNodes() {
        return jdbc.sql("SELECT " + FIELDS + " FROM t_department ORDER BY sort_order,id")
                .query(Department.class).list();
    }

    PageResult<Department> list(String pattern, String status, SystemChecks.Page page) {
        int total = jdbc.sql("SELECT COUNT(*) " + FILTER).param("pattern", pattern).param("status", status)
                .query(Integer.class).single();
        var rows = jdbc.sql("SELECT " + FIELDS + FILTER + "ORDER BY sort_order,id LIMIT :size OFFSET :start")
                .param("pattern", pattern).param("status", status).param("size", page.size())
                .param("start", page.offset()).query(Department.class).list();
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
