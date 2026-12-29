package com.prdmanage.module.rd.imp;

import com.prdmanage.module.performance.review.ReviewSourceLock;

import static com.prdmanage.module.rd.imp.RdImportTypes.*;

import com.prdmanage.module.rd.RdTypes.Role;
import com.prdmanage.module.rd.RdTypes.TaskStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class RdImportDataMapper {
    private final JdbcClient jdbc;

    RdImportDataMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Long> projects(String name) {
        return jdbc.sql("""
                SELECT id FROM t_rd_project WHERE CAST(TRIM(name) AS BINARY)=CAST(:name AS BINARY)
                ORDER BY id LIMIT 2
                """).param("name", name).query(Long.class).list();
    }

    long insertProject(SheetName info, String number, Long manager, LocalDateTime now) {
        var key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO t_rd_project(project_no,name,manager_id,project_type,development_type,project_size,
                                         status,description,create_time,update_time)
                VALUES (:no,:name,:manager,'SOFTWARE','ITERATION','MEDIUM','IN_PROGRESS',:description,:now,:now)
                """).param("no", number).param("name", info.project()).param("manager", manager)
                .param("description", info.internalNo().isEmpty() ? null : "内部编号：" + info.internalNo())
                .param("now", now).update(key, "id");
        return key.getKeyAs(Number.class).longValue();
    }

    Long person(String name) {
        return jdbc.sql("""
                SELECT id FROM t_user WHERE TRIM(display_name)=:name
                ORDER BY (status='ACTIVE') DESC,id LIMIT 1
                """).param("name", name).query(Long.class).optional().orElse(null);
    }

    long rootDepartment() {
        return jdbc.sql("SELECT id FROM t_department WHERE dept_no='ROOT'").query(Long.class).single();
    }

    void member(long project, long user, LocalDateTime now) {
        jdbc.sql("""
                INSERT INTO t_rd_project_member(project_id,user_id,create_time,update_time)
                VALUES (:project,:user,:now,:now)
                ON DUPLICATE KEY UPDATE user_id=t_rd_project_member.user_id
                """).param("project", project).param("user", user).param("now", now).update();
    }

    Long findPackage(long project, String name) {
        var found = jdbc.sql("""
                SELECT id FROM t_rd_task_package
                WHERE project_id=:project AND CAST(TRIM(name) AS BINARY)=CAST(:name AS BINARY)
                ORDER BY id LIMIT 2
                """).param("project", project).param("name", name).query(Long.class).list();
        return unique(found, "AMBIGUOUS_PACKAGE_NAME", "项目中有多个同名任务包");
    }

    long insertPackage(long project, RowSpec row, String number, long issuer, LocalDate businessDate,
                       LocalDate due, LocalDateTime now) {
        var key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO t_rd_task_package(project_id,package_no,name,source_description,issued_by,issued_on,
                                               due_date,description,create_time,update_time)
                VALUES (:project,:no,:name,:source,:issuer,:issuedOn,:due,:description,:now,:now)
                """).param("project", project).param("no", number).param("name", row.work())
                .param("source", row.parent().isEmpty() ? null : "父记录：" + row.parent()).param("issuer", issuer)
                .param("issuedOn", businessDate).param("due", due).param("description", row.remarks())
                .param("now", now).update(key, "id");
        return key.getKeyAs(Number.class).longValue();
    }

    Long findTask(long project, Long taskPackage, String name) {
        var found = jdbc.sql("""
                SELECT id FROM t_rd_task WHERE project_id=:project AND package_id <=> :package
                    AND CAST(TRIM(name) AS BINARY)=CAST(:name AS BINARY)
                ORDER BY id LIMIT 2
                """).param("project", project).param("package", taskPackage).param("name", name)
                .query(Long.class).list();
        return unique(found, "AMBIGUOUS_TASK_NAME", "项目同一任务包中有多个同名任务");
    }

    private static Long unique(List<Long> rows, String code, String reason) {
        if (rows.size() > 1) throw invalid(code, reason);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    long insertTask(long project, Long taskPackage, String number, String name, TaskDates dates, LocalDateTime now) {
        ReviewSourceLock.lock(jdbc);
        var key = new GeneratedKeyHolder();
        long order = jdbc.sql("SELECT COALESCE(MAX(sort_order),0) FROM t_rd_task WHERE project_id=:project")
                .param("project", project).query(Long.class).single() + 1;
        if (order > Integer.MAX_VALUE) throw invalid("SORT_ORDER_EXHAUSTED", "项目任务顺序号已达上限");
        taskFields("""
                INSERT INTO t_rd_task(project_id,package_id,task_no,name,status,planned_end_date,actual_end_date,
                                      description,sort_order,create_time,update_time)
                VALUES (:project,:package,:no,:name,:status,:planned,:actual,:description,:order,:now,:now)
                """, dates, now).param("project", project).param("package", taskPackage).param("no", number)
                .param("name", name).param("order", order).update(key, "id");
        return key.getKeyAs(Number.class).longValue();
    }

    void updateTask(long id, TaskDates dates, LocalDateTime now) {
        ReviewSourceLock.rd(jdbc, id);
        taskFields("""
                UPDATE t_rd_task SET status=:status,planned_end_date=:planned,actual_end_date=:actual,
                    description=:description,update_time=:now,version=version+1 WHERE id=:id
                """, dates, now).param("id", id).update();
    }

    private JdbcClient.StatementSpec taskFields(String sql, TaskDates dates, LocalDateTime now) {
        return jdbc.sql(sql).param("status", dates.status().name()).param("planned", dates.planned())
                .param("actual", dates.actual()).param("description", dates.description()).param("now", now);
    }

    void removeTaskPeople(long task) {
        ReviewSourceLock.rd(jdbc, task);
        jdbc.sql("DELETE FROM t_rd_task_participant WHERE task_id=:task").param("task", task).update();
    }

    void taskPerson(long task, Role role, long person, LocalDateTime now) {
        ReviewSourceLock.rd(jdbc, task);
        jdbc.sql("""
                INSERT INTO t_rd_task_participant(task_id,role,user_id,create_time) VALUES (:task,:role,:person,:now)
                """).param("task", task).param("role", role.name()).param("person", person).param("now", now).update();
    }

    int recalculateDates(long project, LocalDateTime now) {
        return jdbc.sql("""
                UPDATE t_rd_project p
                JOIN (SELECT MIN(planned_end_date) start_date,MAX(planned_end_date) planned_end_date,
                             MAX(actual_end_date) actual_end_date FROM t_rd_task WHERE project_id=:id) tally
                SET p.start_date=tally.start_date,p.planned_end_date=tally.planned_end_date,
                    p.actual_end_date=tally.actual_end_date,p.update_time=:now,p.version=p.version+1
                WHERE p.id=:id
                """).param("id", project).param("now", now).update();
    }

    record TaskDates(TaskStatus status, LocalDate planned, LocalDate actual, String description) {}
}
