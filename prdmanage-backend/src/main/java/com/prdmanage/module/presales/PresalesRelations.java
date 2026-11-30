package com.prdmanage.module.presales;

import static com.prdmanage.module.presales.PresalesTypes.*;

import com.prdmanage.module.issue.IssueChecks;
import com.prdmanage.module.presales.PresalesMapper.Stored;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class PresalesRelations {
    private static final Comparator<ParticipantWrite> PARTICIPANT_ORDER =
            Comparator.comparingLong(ParticipantWrite::userId).thenComparing(ParticipantWrite::role);

    private final JdbcClient jdbc;

    PresalesRelations(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Map<Long, List<OwnerRef>> ownersBySupports(Collection<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        var rows = jdbc.sql("""
                SELECT p.support_id,p.user_id,u.display_name
                FROM t_presales_support_participant p JOIN t_user u ON u.id=p.user_id
                WHERE p.support_id IN (:ids) AND p.role='OWNER'
                ORDER BY p.support_id,p.user_id
                """).param("ids", ids).query(OwnerRow.class).list();
        Map<Long, List<OwnerRef>> result = new HashMap<>();
        for (var row : rows) {
            result.computeIfAbsent(row.supportId(), ignored -> new ArrayList<>())
                    .add(new OwnerRef(row.userId(), row.displayName()));
        }
        return result;
    }

    List<Participant> participants(long id) {
        return jdbc.sql("""
                SELECT p.role,u.id AS user_id,u.display_name,u.user_no,d.name AS department_name,u.status
                FROM t_presales_support_participant p JOIN t_user u ON u.id=p.user_id
                JOIN t_department d ON d.id=u.department_id
                WHERE p.support_id=:id
                ORDER BY CASE p.role WHEN 'OWNER' THEN 0 WHEN 'REVIEWER' THEN 1 ELSE 2 END,u.id
                """).param("id", id).query(Participant.class).list();
    }

    void replaceParticipants(long id, List<ParticipantWrite> requested, boolean requireOwner, LocalDateTime now) {
        var existing = new LinkedHashSet<>(participants(id).stream().map(p -> new ParticipantWrite(p.role(), p.userId())).toList());
        var desired = requested == null ? existing : new LinkedHashSet<>(requested);
        if (requested != null && desired.size() != requested.size()) {
            throw IssueChecks.field("participants", "同一人员及职责不能重复");
        }
        if (!requireOwner && desired.equals(existing)) return;
        var active = activeUsers(desired);
        if (requireOwner && desired.stream().noneMatch(p -> p.role() == Role.OWNER && active.contains(p.userId()))) {
            throw IssueChecks.field("participants", "至少选择一名启用责任人");
        }
        var additions = desired.stream().filter(p -> !existing.contains(p)).sorted(PARTICIPANT_ORDER).toList();
        if (additions.stream().anyMatch(p -> !active.contains(p.userId()))) {
            throw IssueChecks.field("participants", "新增参与人须为启用账号");
        }
        additions.forEach(p -> addParticipant(id, p, now));
        existing.stream().filter(p -> !desired.contains(p)).sorted(PARTICIPANT_ORDER).forEach(p -> removeParticipant(id, p));
    }

    private Set<Long> activeUsers(Set<ParticipantWrite> desired) {
        if (desired.isEmpty()) return Set.of();
        var ids = desired.stream().map(ParticipantWrite::userId).distinct().sorted().toList();
        return Set.copyOf(jdbc.sql("""
                SELECT id FROM t_user WHERE id IN (:ids) AND status='ACTIVE' ORDER BY id FOR SHARE
                """).param("ids", ids).query(Long.class).list());
    }

    private void addParticipant(long id, ParticipantWrite person, LocalDateTime now) {
        participantChange("""
                INSERT INTO t_presales_support_participant(support_id,role,user_id,create_time)
                VALUES(:id,:role,:user,:now)
                """, id, person).param("now", now).update();
    }

    private void removeParticipant(long id, ParticipantWrite person) {
        participantChange("DELETE FROM t_presales_support_participant WHERE support_id=:id AND role=:role AND user_id=:user",
                id, person).update();
    }

    private JdbcClient.StatementSpec participantChange(String sql, long id, ParticipantWrite person) {
        return jdbc.sql(sql).param("id", id).param("role", person.role().name()).param("user", person.userId());
    }

    List<Long> owners(long id) {
        return jdbc.sql("""
                SELECT user_id FROM t_presales_support_participant WHERE support_id=:id AND role='OWNER' ORDER BY user_id
                """).param("id", id).query(Long.class).list();
    }

    void replaceOaOwners(long id, List<Long> existing, List<Long> desired, LocalDateTime now) {
        if (desired == null) return;
        desired.stream().distinct().sorted().filter(user -> !existing.contains(user))
                .forEach(user -> addParticipant(id, new ParticipantWrite(Role.OWNER, user), now));
        existing.stream().filter(user -> !desired.contains(user))
                .forEach(user -> removeParticipant(id, new ParticipantWrite(Role.OWNER, user)));
    }

    void clearParticipants(long id) {
        jdbc.sql("DELETE FROM t_presales_support_participant WHERE support_id=:id").param("id", id).update();
    }

    List<Attachment> attachments(long id) {
        return jdbc.sql("""
                SELECT a.file_id,a.purpose,f.original_name,f.media_type,f.size_bytes,a.create_time
                FROM t_presales_support_attachment a JOIN t_file f ON f.id=a.file_id
                WHERE a.support_id=:id AND f.state='BOUND' ORDER BY a.file_id
                """).param("id", id).query(Attachment.class).list();
    }

    List<Long> attachmentIds(long id, AttachmentPurpose purpose) {
        return jdbc.sql("""
                SELECT file_id FROM t_presales_support_attachment WHERE support_id=:id AND purpose=:purpose ORDER BY file_id
                """).param("id", id).param("purpose", purpose.name()).query(Long.class).list();
    }

    List<Transition> transitions(long id) {
        return jdbc.sql("""
                SELECT t.id,t.actor_id,u.display_name AS actor_name,t.action,t.from_status,t.to_status,t.reason,t.create_time
                FROM t_presales_support_transition t JOIN t_user u ON u.id=t.actor_id
                WHERE t.support_id=:id ORDER BY t.create_time,t.id
                """).param("id", id).query(Transition.class).list();
    }

    void log(Stored before, Status target, TransitionAction action, long actor, String reason, LocalDateTime now) {
        log(before.id(), before.status(), target, action, actor, reason, now);
    }

    void log(long id, Status before, Status target, TransitionAction action, long actor, String reason, LocalDateTime now) {
        jdbc.sql("""
                INSERT INTO t_presales_support_transition(support_id,actor_id,action,from_status,to_status,reason,create_time)
                VALUES(:id,:actor,:action,:before,:after,:reason,:now)
                """).param("id", id).param("actor", actor).param("action", action.name())
                .param("before", before.name()).param("after", target.name()).param("reason", reason)
                .param("now", now).update();
    }

    List<Long> preferredUsers(long id) {
        return jdbc.sql("""
                SELECT user_id FROM (
                    SELECT proposed_by AS user_id,1 AS rank_no FROM t_presales_support WHERE id=:id
                    UNION ALL SELECT assigned_by,2 FROM t_presales_support WHERE id=:id AND assigned_by IS NOT NULL
                    UNION ALL SELECT user_id,3 FROM t_presales_support_participant WHERE support_id=:id
                    UNION ALL SELECT m.user_id,4 FROM t_presales_support s
                        JOIN t_rd_project_member m ON m.project_id=s.rd_project_id WHERE s.id=:id
                ) candidates GROUP BY user_id ORDER BY MIN(rank_no),user_id
                """).param("id", id).query(Long.class).list();
    }

    private record OwnerRow(long supportId, long userId, String displayName) {}
}
