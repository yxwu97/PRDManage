package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.*;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.module.issue.IssueMapper.Stored;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class IssueRelations {
    private static final Comparator<ParticipantWrite> PARTICIPANT_ORDER =
            Comparator.comparingLong(ParticipantWrite::userId).thenComparing(ParticipantWrite::role);
    private final JdbcClient jdbc;
    private final BusinessClock clock;

    IssueRelations(JdbcClient jdbc, BusinessClock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    List<Participant> participants(long issueId) {
        return jdbc.sql("""
                SELECT p.role,u.id AS user_id,u.display_name,u.user_no,d.name AS department_name,u.status
                FROM t_issue_participant p JOIN t_user u ON u.id=p.user_id
                JOIN t_department d ON d.id=u.department_id
                WHERE p.issue_id=:id
                ORDER BY CASE p.role WHEN 'OWNER' THEN 0 WHEN 'REVIEWER' THEN 1 ELSE 2 END,u.id
                """).param("id", issueId).query(Participant.class).list();
    }

    Map<Long, List<OwnerRef>> ownersByIssues(Collection<Long> issueIds) {
        if (issueIds.isEmpty()) return Map.of();
        var owners = new LinkedHashMap<Long, List<OwnerRef>>();
        jdbc.sql("""
                SELECT p.issue_id,u.id,u.display_name
                FROM t_issue_participant p JOIN t_user u ON u.id=p.user_id
                WHERE p.issue_id IN (:ids) AND p.role='OWNER'
                ORDER BY p.issue_id,p.user_id
                """).param("ids", issueIds).query(rs -> {
            var group = owners.computeIfAbsent(rs.getLong("issue_id"), id -> new ArrayList<>());
            group.add(new OwnerRef(rs.getLong("id"), rs.getString("display_name")));
        });
        return owners;
    }

    void replaceParticipants(long issueId, List<ParticipantWrite> desired, boolean assigning) {
        if (desired == null) {
            return;
        }
        var existing = new LinkedHashSet<>(participants(issueId).stream()
                .map(p -> new ParticipantWrite(p.role(), p.userId())).toList());
        var requested = new LinkedHashSet<>(desired);
        if (requested.size() != desired.size()) {
            throw IssueChecks.field("participants", "同一人员及职责不能重复");
        }
        if (!assigning && requested.equals(existing)) {
            return;
        }
        Set<Long> active = activeUsers(requested);
        if (requested.stream().noneMatch(person -> person.role() == Role.OWNER && active.contains(person.userId()))) {
            throw IssueChecks.field("participants", "至少选择一名启用责任人");
        }
        requested.stream().filter(person -> !existing.contains(person)).sorted(PARTICIPANT_ORDER)
                .forEach(person -> addActiveParticipant(issueId, person, active));
        existing.stream().filter(person -> !requested.contains(person)).sorted(PARTICIPANT_ORDER)
                .forEach(person -> removeParticipant(issueId, person));
    }

    private Set<Long> activeUsers(Set<ParticipantWrite> desired) {
        if (desired.isEmpty()) {
            return Set.of();
        }
        var ids = desired.stream().map(ParticipantWrite::userId).distinct().sorted().toList();
        return Set.copyOf(jdbc.sql("""
                SELECT id FROM t_user WHERE id IN (:ids) AND status='ACTIVE' ORDER BY id FOR SHARE
                """).param("ids", ids).query(Long.class).list());
    }

    private void addActiveParticipant(long issueId, ParticipantWrite person, Set<Long> active) {
        if (!active.contains(person.userId())) {
            throw IssueChecks.field("participants", "新增参与人须为启用账号");
        }
        addParticipant(issueId, person);
    }

    private void addParticipant(long issueId, ParticipantWrite person) {
        participantChange("""
                INSERT INTO t_issue_participant(issue_id,role,user_id,create_time)
                VALUES(:id,:role,:user,:now)
                """, issueId, person).param("now", clock.utcDateTime()).update();
    }

    private void removeParticipant(long issueId, ParticipantWrite person) {
        participantChange("DELETE FROM t_issue_participant WHERE issue_id=:id AND role=:role AND user_id=:user",
                issueId, person).update();
    }

    private JdbcClient.StatementSpec participantChange(String sql, long issueId, ParticipantWrite person) {
        return jdbc.sql(sql).param("id", issueId).param("role", person.role().name()).param("user", person.userId());
    }

    List<Long> oaOwners(long issueId) {
        return jdbc.sql("""
                SELECT user_id FROM t_issue_participant WHERE issue_id=:id AND role='OWNER' ORDER BY user_id
                """).param("id", issueId).query(Long.class).list();
    }

    void replaceOaOwners(long issueId, List<Long> existing, List<Long> desired) {
        desired.stream().filter(id -> !existing.contains(id))
                .forEach(id -> addParticipant(issueId, new ParticipantWrite(Role.OWNER, id)));
        existing.stream().filter(id -> !desired.contains(id))
                .forEach(id -> removeParticipant(issueId, new ParticipantWrite(Role.OWNER, id)));
    }

    void clearOwners(long issueId) {
        jdbc.sql("DELETE FROM t_issue_participant WHERE issue_id=:id AND role='OWNER'").param("id", issueId).update();
    }

    List<Attachment> attachments(long issueId) {
        return jdbc.sql("""
                SELECT a.file_id,a.purpose,f.original_name,f.media_type,f.size_bytes,a.create_time
                FROM t_issue_attachment a JOIN t_file f ON f.id=a.file_id
                WHERE a.issue_id=:id AND f.state='BOUND' ORDER BY a.file_id
                """).param("id", issueId).query(Attachment.class).list();
    }

    List<Long> attachmentIds(long issueId, AttachmentPurpose purpose) {
        return jdbc.sql("""
                SELECT file_id FROM t_issue_attachment WHERE issue_id=:id AND purpose=:purpose ORDER BY file_id
                """).param("id", issueId).param("purpose", purpose.name()).query(Long.class).list();
    }

    List<Transition> transitions(long issueId) {
        return jdbc.sql("""
                SELECT t.id,t.actor_id,u.display_name AS actor_name,t.action,t.from_status,t.to_status,
                    t.reason,t.verification_note,t.create_time
                FROM t_issue_transition t JOIN t_user u ON u.id=t.actor_id
                WHERE t.issue_id=:id ORDER BY t.create_time,t.id
                """).param("id", issueId).query(Transition.class).list();
    }

    void log(Stored before, Status target, TransitionRequest request, long actor, LocalDateTime now) {
        log(before, target, TransitionAction.valueOf(request.action().name()), actor, now,
                request.reason(), request.verificationNote());
    }

    void log(Stored before, Status target, TransitionAction action, long actor, LocalDateTime now) {
        log(before, target, action, actor, now, null, null);
    }

    void log(long issueId, Status source, Status target, TransitionAction action, long actor, LocalDateTime now) {
        log(issueId, source, target, action, actor, now, null, null);
    }

    private void log(Stored before, Status target, TransitionAction action, long actor, LocalDateTime now,
                     String reason, String note) {
        log(before.id(), before.status(), target, action, actor, now, reason, note);
    }

    private void log(long issueId, Status source, Status target, TransitionAction action, long actor, LocalDateTime now,
                     String reason, String note) {
        jdbc.sql("""
                INSERT INTO t_issue_transition(issue_id,actor_id,action,from_status,to_status,reason,verification_note,
                    create_time)
                VALUES(:id,:actor,:action,:before,:after,:reason,:note,:now)
                """).param("id", issueId).param("actor", actor).param("action", action.name())
                .param("before", source.name()).param("after", target.name()).param("reason", reason)
                .param("note", note).param("now", now).update();
    }

    List<Long> preferredUsers(long issueId) {
        return jdbc.sql("""
                SELECT user_id FROM (
                    SELECT proposed_by AS user_id,1 AS rank_no FROM t_issue WHERE id=:id
                    UNION ALL SELECT assigned_by,2 FROM t_issue WHERE id=:id AND assigned_by IS NOT NULL
                    UNION ALL SELECT user_id,3 FROM t_issue_participant WHERE issue_id=:id
                    UNION ALL SELECT m.user_id,4 FROM t_issue i
                        JOIN t_rd_project_member m ON m.project_id=i.rd_project_id WHERE i.id=:id
                ) candidates GROUP BY user_id ORDER BY MIN(rank_no),user_id
                """).param("id", issueId).query(Long.class).list();
    }
}
