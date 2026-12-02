package com.prdmanage.module.rd;

import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.rd.RdTypes.Member;
import com.prdmanage.module.rd.RdTypes.MemberWrite;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class RdMemberMapper {
    private static final String PROJECTION = """
            SELECT m.user_id,u.user_no,u.display_name,d.name AS department_name,u.status,
                   m.responsibility,m.description,m.create_time,m.update_time,counts.*
              FROM t_rd_project_member m JOIN t_user u ON u.id=m.user_id
              JOIN t_department d ON d.id=u.department_id
              JOIN LATERAL (
                  SELECT %s
                  FROM t_rd_task_participant task_owner JOIN t_rd_task t ON t.id=task_owner.task_id
                  WHERE task_owner.role='OWNER' AND task_owner.user_id=m.user_id
                    AND t.project_id=m.project_id AND (%s)
              ) counts ON TRUE
              WHERE m.project_id=:projectId
            """;
    private final JdbcClient jdbc;

    RdMemberMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Member> list(long projectId, long offset, int limit, SqlScope taskScope, LocalDate businessDate) {
        return progress(projectId, taskScope, businessDate, " ORDER BY m.user_id LIMIT :limit OFFSET :offset")
                .param("offset", offset).param("limit", limit).query(Member.class).list();
    }

    int count(long projectId) {
        return jdbc.sql("SELECT COUNT(*) FROM t_rd_project_member WHERE project_id=:projectId")
                .param("projectId", projectId).query(Integer.class).single();
    }

    Optional<Member> find(long projectId, long userId, SqlScope taskScope, LocalDate businessDate) {
        return progress(projectId, taskScope, businessDate, " AND m.user_id=:userId")
                .param("userId", userId).query(Member.class).optional();
    }

    private JdbcClient.StatementSpec progress(long projectId, SqlScope scope, LocalDate businessDate, String suffix) {
        return jdbc.sql(PROJECTION.formatted(RdTaskSql.PROGRESS_COUNTS, scope.predicate()) + suffix)
                .param("projectId", projectId).param("businessDate", businessDate).params(scope.parameters());
    }

    void insert(long projectId, long userId, MemberWrite input, LocalDateTime now) {
        fields("""
                INSERT INTO t_rd_project_member(project_id,user_id,responsibility,description,create_time,update_time)
                VALUES (:project,:user,:responsibility,:description,:now,:now)
                """, projectId, userId, input, now).update();
    }

    void update(long projectId, long userId, MemberWrite input, LocalDateTime now) {
        fields("""
                UPDATE t_rd_project_member SET responsibility=:responsibility,description=:description,update_time=:now
                WHERE project_id=:project AND user_id=:user
                """, projectId, userId, input, now).update();
    }

    void delete(long projectId, long userId) {
        jdbc.sql("DELETE FROM t_rd_project_member WHERE project_id=:project AND user_id=:user")
                .param("project", projectId).param("user", userId).update();
    }

    List<String> openTasks(long projectId, long userId) {
        return jdbc.sql("""
                SELECT t.task_no FROM t_rd_task t WHERE t.project_id=:project
                        AND t.status IN ('NOT_STARTED','IN_PROGRESS','ON_HOLD')
                        AND EXISTS(SELECT 1 FROM t_rd_task_participant participant
                                   WHERE participant.task_id=t.id AND participant.user_id=:user)
                ORDER BY t.id
                """).param("project", projectId).param("user", userId).query(String.class).list();
    }

    private JdbcClient.StatementSpec fields(String sql, long projectId, long userId, MemberWrite input,
                                             LocalDateTime now) {
        return jdbc.sql(sql).param("project", projectId).param("user", userId)
                .param("responsibility", input.responsibility()).param("description", RdChecks.text(input.description(), "description")).param("now", now);
    }
}
