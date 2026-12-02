package com.prdmanage.module.system;

import com.prdmanage.common.PageResult;
import com.prdmanage.module.system.role.RoleTypes.RoleOption;
import com.prdmanage.module.system.SystemDtos.User;
import com.prdmanage.module.system.SystemDtos.UserOption;
import com.prdmanage.module.system.SystemDtos.UserWrite;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class UserMapper {

    private static final String FIELDS = """
            u.id,u.user_no,u.display_name,u.department_id,d.name AS department_name,u.job_title,u.phone,
            u.email,u.status,u.is_system_admin AS system_admin,(u.password_hash IS NOT NULL) AS password_set,
            u.version,u.create_time,u.update_time
            """;
    private static final String JOIN = " FROM t_user u JOIN t_department d ON d.id=u.department_id ";
    private static final String OPTION_FIELDS = "u.id AS user_id,u.display_name,u.user_no,d.name AS department_name,u.status";
    private static final String SEARCH = """
            WHERE (u.display_name LIKE :pattern ESCAPE '!' OR LOWER(u.user_no) LIKE LOWER(:pattern) ESCAPE '!')
            """;
    private static final String FILTERS = """
            AND (:status IS NULL OR u.status=:status) AND (:departmentId IS NULL OR u.department_id=:departmentId)
            AND (:roleId IS NULL OR EXISTS(
                SELECT 1 FROM t_role r WHERE r.id=:roleId AND r.status='ACTIVE'
                  AND (EXISTS(SELECT 1 FROM t_user_role ur WHERE ur.role_id=r.id AND ur.user_id=u.id)
                    OR EXISTS(SELECT 1 FROM t_department_role dr WHERE dr.role_id=r.id AND dr.department_id=u.department_id))))
            """;
    private final JdbcClient jdbc;

    UserMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<UserRow> get(long id) {
        return jdbc.sql("SELECT " + FIELDS + JOIN + "WHERE u.id=:id")
                .param("id", id).query(UserRow.class).optional();
    }

    Optional<LockedUser> lock(long id) {
        return jdbc.sql("SELECT department_id,status,version FROM t_user WHERE id=:id FOR UPDATE")
                .param("id", id).query(LockedUser.class).optional();
    }

    public void lockLoginNumberAllocation() {
        jdbc.sql("SELECT next_value FROM t_number_sequence WHERE sequence_key='OA_USER' FOR UPDATE")
                .query(Long.class).single();
    }

    boolean loginTaken(String number) {
        return jdbc.sql("SELECT EXISTS(SELECT 1 FROM t_user WHERE user_no IN (:number,UPPER(:number)))")
                .param("number", number).query(Boolean.class).single();
    }

    boolean departmentActive(long id) {
        return jdbc.sql("SELECT EXISTS(SELECT 1 FROM t_department WHERE id=:id AND status='ACTIVE')")
                .param("id", id).query(Boolean.class).single();
    }

    PageResult<UserRow> list(String pattern, String status, Long departmentId, Long roleId, SystemChecks.Page page) {
        String where = JOIN + SEARCH + FILTERS;
        int total = filters(jdbc.sql("SELECT COUNT(*) " + where), pattern, status, departmentId, roleId)
                .query(Integer.class).single();
        var rows = filters(jdbc.sql("SELECT " + FIELDS + where + "ORDER BY u.update_time DESC,u.id DESC"
                        + " LIMIT :size OFFSET :start"), pattern, status, departmentId, roleId)
                .param("size", page.size()).param("start", page.offset()).query(UserRow.class).list();
        return new PageResult<>(rows, total, page.number(), page.size());
    }

    PageResult<UserOption> options(String pattern, boolean includeInactive, SystemChecks.Page page) {
        String where = JOIN + SEARCH + (includeInactive ? "" : " AND u.status='ACTIVE' ");
        int total = jdbc.sql("SELECT COUNT(*) " + where).param("pattern", pattern).query(Integer.class).single();
        var rows = jdbc.sql("SELECT " + OPTION_FIELDS + where
                        + "ORDER BY u.display_name,u.id LIMIT :size OFFSET :start")
                .param("pattern", pattern).param("size", page.size()).param("start", page.offset())
                .query(UserOption.class).list();
        return new PageResult<>(rows, total, page.number(), page.size());
    }

    PageResult<UserOption> optionById(long userId, SystemChecks.Page page) {
        var rows = jdbc.sql("SELECT " + OPTION_FIELDS + JOIN + "WHERE u.id=:userId")
                .param("userId", userId).query(UserOption.class).list();
        return new PageResult<>(rows, rows.size(), 1, page.size());
    }

    long insert(String number, UserWrite data, String passwordHash, LocalDateTime now) {
        var keys = new GeneratedKeyHolder();
        values(jdbc.sql("""
                INSERT INTO t_user(user_no,display_name,department_id,job_title,phone,email,status,
                    password_hash,create_time,update_time)
                VALUES (:number,:name,:departmentId,:jobTitle,:phone,:email,'ACTIVE',:passwordHash,:now,:now)
                """), data, now).param("number", number).param("passwordHash", passwordHash).update(keys, "id");
        return keys.getKey().longValue();
    }

    void update(long id, UserWrite data, LocalDateTime now) {
        values(jdbc.sql("""
                UPDATE t_user SET display_name=:name,department_id=:departmentId,job_title=:jobTitle,
                    phone=:phone,email=:email,
                    version=version+1,update_time=:now WHERE id=:id
                """), data, now).param("id", id).update();
    }

    void disable(long id, LocalDateTime now) {
        jdbc.sql("""
                UPDATE t_user SET status='DISABLED',session_epoch=session_epoch+1,version=version+1,
                    update_time=:now WHERE id=:id
                """).param("id", id).param("now", now).update();
    }

    void enable(long id, LocalDateTime now) {
        jdbc.sql("UPDATE t_user SET status='ACTIVE',version=version+1,update_time=:now WHERE id=:id")
                .param("id", id).param("now", now).update();
    }

    void touch(long id, LocalDateTime now) {
        jdbc.sql("UPDATE t_user SET update_time=:now,version=version+1 WHERE id=:id")
                .param("id", id).param("now", now).update();
    }

    void reset(long id, String passwordHash, LocalDateTime now) {
        jdbc.sql("""
                UPDATE t_user SET password_hash=:passwordHash,session_epoch=session_epoch+1,
                    version=version+1,update_time=:now WHERE id=:id
                """).param("id", id).param("passwordHash", passwordHash).param("now", now).update();
    }

    private JdbcClient.StatementSpec filters(JdbcClient.StatementSpec statement, String pattern, String status,
                                             Long departmentId, Long roleId) {
        return statement.param("pattern", pattern).param("status", status).param("departmentId", departmentId)
                .param("roleId", roleId);
    }

    private JdbcClient.StatementSpec values(JdbcClient.StatementSpec statement, UserWrite data, LocalDateTime now) {
        return statement.param("name", data.displayName().strip()).param("departmentId", data.departmentId())
                .param("jobTitle", SystemChecks.text(data.jobTitle())).param("phone", SystemChecks.text(data.phone()))
                .param("email", SystemChecks.text(data.email())).param("now", now);
    }

    record UserRow(long id, String userNo, String displayName, long departmentId, String departmentName,
                   String jobTitle, String phone, String email, String status, boolean systemAdmin, boolean passwordSet,
                   long version, LocalDateTime createTime, LocalDateTime updateTime) {
        User view(List<RoleOption> direct, List<RoleOption> inherited) {
            return new User(id, userNo, displayName, departmentId, departmentName, jobTitle, phone, email, status,
                    systemAdmin, passwordSet, version, createTime, updateTime, direct, inherited);
        }
    }

    record LockedUser(long departmentId, String status, long version) {
    }
}
