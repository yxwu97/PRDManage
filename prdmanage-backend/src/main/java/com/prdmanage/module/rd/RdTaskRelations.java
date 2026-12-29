package com.prdmanage.module.rd;

import com.prdmanage.module.performance.review.ReviewSourceLock;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.module.rd.RdTypes.Attachment;
import com.prdmanage.module.rd.RdTypes.Participant;
import com.prdmanage.module.rd.RdTypes.ParticipantWrite;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class RdTaskRelations {
    private final JdbcClient jdbc;
    private final BusinessClock clock;

    RdTaskRelations(JdbcClient jdbc, BusinessClock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    List<Participant> participants(long taskId) {
        return jdbc.sql("""
                SELECT relation.role,u.id AS user_id,u.display_name,u.user_no,
                       d.name AS department_name,u.status
                FROM t_rd_task_participant relation JOIN t_user u ON u.id=relation.user_id
                JOIN t_department d ON d.id=u.department_id
                WHERE relation.task_id=:id ORDER BY relation.role,relation.user_id
                """).param("id", taskId).query(Participant.class).list();
    }

    List<Attachment> attachments(long taskId) {
        return jdbc.sql("""
                SELECT a.file_id,f.original_name,f.media_type,f.size_bytes,a.create_time
                FROM t_rd_task_attachment a JOIN t_file f ON f.id=a.file_id
                WHERE a.task_id=:id AND f.state='BOUND' ORDER BY a.file_id
                """).param("id", taskId).query(Attachment.class).list();
    }

    boolean hasActiveOwner(long taskId) {
        return jdbc.sql("""
                SELECT 1 FROM t_rd_task_participant relation
                JOIN t_user u ON u.id=relation.user_id AND u.status='ACTIVE'
                WHERE relation.task_id=:id AND relation.role='OWNER' LIMIT 1 FOR SHARE
                """).param("id", taskId).query(Integer.class).optional().isPresent();
    }

    void replaceParticipants(long projectId, long taskId, List<ParticipantWrite> desired) {
        ReviewSourceLock.rd(jdbc, taskId);
        if (desired == null) {
            return;
        }
        Set<ParticipantWrite> requested = new LinkedHashSet<>(desired);
        if (requested.size() != desired.size()) {
            throw RdChecks.field("participants", "同一人员及职责不能重复");
        }
        Set<ParticipantWrite> existing = new LinkedHashSet<>(participants(taskId).stream()
                .map(participant -> new ParticipantWrite(participant.role(), participant.userId())).toList());
        requested.stream().filter(person -> !existing.contains(person)).forEach(person -> requireMember(projectId, person));
        existing.stream().filter(person -> !requested.contains(person)).forEach(person -> delete(taskId, person));
        requested.stream().filter(person -> !existing.contains(person)).forEach(person -> insert(taskId, person));
    }

    private void requireMember(long projectId, ParticipantWrite person) {
        boolean member = jdbc.sql("""
                SELECT 1 FROM t_rd_project_member m JOIN t_user u ON u.id=m.user_id AND u.status='ACTIVE'
                WHERE m.project_id=:project AND m.user_id=:user FOR SHARE
                """).param("project", projectId).param("user", person.userId()).query(Integer.class).optional().isPresent();
        if (!member) {
            throw RdChecks.field("participants", "新增参与人须为启用的项目成员");
        }
    }

    private void delete(long taskId, ParticipantWrite person) {
        relation("""
                DELETE FROM t_rd_task_participant WHERE task_id=:task AND role=:role AND user_id=:user
                """, taskId, person).update();
    }

    private void insert(long taskId, ParticipantWrite person) {
        relation("""
                INSERT INTO t_rd_task_participant(task_id,role,user_id,create_time) VALUES (:task,:role,:user,:now)
                """, taskId, person).param("now", clock.utcDateTime()).update();
    }

    private JdbcClient.StatementSpec relation(String sql, long taskId, ParticipantWrite person) {
        return jdbc.sql(sql).param("task", taskId).param("role", person.role().name()).param("user", person.userId());
    }

    List<Long> preferredUsers(long taskId) {
        return jdbc.sql("""
                SELECT p.manager_id AS user_id FROM t_rd_task t JOIN t_rd_project p ON p.id=t.project_id
                WHERE t.id=:id AND p.manager_id IS NOT NULL
                UNION SELECT m.user_id FROM t_rd_task t JOIN t_rd_project_member m ON m.project_id=t.project_id
                WHERE t.id=:id
                UNION SELECT u.user_id FROM t_rd_task_participant u WHERE u.task_id=:id
                ORDER BY user_id
                """).param("id", taskId).query(Long.class).list();
    }
}
