package com.prdmanage.module.integration;

import static com.prdmanage.module.integration.IntegrationMergeTypes.MergeCandidate;
import static com.prdmanage.module.integration.IntegrationTypes.WarrantyUnit;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class IntegrationProjectMergeMapper {
    private static final String TARGET = "target_type='INTEGRATION_PROJECT' AND ";
    private final JdbcClient jdbc;

    IntegrationProjectMergeMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<MergeCandidate> preview(List<Long> ids) {
        return jdbc.sql("""
                SELECT p.id,p.version,p.project_no,p.name,p.oa_customer_names,p.status,
                       p.archived_at IS NOT NULL AS archived,p.create_time,
                       (SELECT COUNT(*) FROM t_issue i WHERE i.integration_project_id=p.id) AS issue_count,
                       (SELECT COUNT(*) FROM t_installed_device d WHERE d.project_id=p.id) AS device_count,
                       (SELECT COUNT(*) FROM t_integration_task t WHERE t.project_id=p.id) AS task_count,
                       (SELECT COUNT(*) FROM t_document d
                        WHERE d.target_type='INTEGRATION_PROJECT' AND d.target_id=p.id) AS document_count,
                       (SELECT COUNT(*) FROM t_integration_contact c WHERE c.project_id=p.id) AS contact_count,
                       (SELECT COUNT(*) FROM t_presales_support s WHERE s.integration_project_id=p.id) AS presales_support_count
                FROM t_integration_project p WHERE p.id IN (:ids)
                """).param("ids", ids).query(MergeCandidate.class).list();
    }

    boolean lockOaDependencies(List<Long> projects) {
        return lockLinks("t_issue", "t_issue_oa_source", "issue_id", projects)
                || lockLinks("t_presales_support", "t_presales_oa_source", "support_id", projects);
    }

    private boolean lockLinks(String table, String sources, String key, List<Long> projects) {
        var imported = jdbc.sql("""
                SELECT src.%s IS NOT NULL FROM %s item
                LEFT JOIN %s src ON src.%s=item.id
                WHERE item.integration_project_id IN (:ids) ORDER BY item.id FOR UPDATE
                """.formatted(key, table, sources, key)).param("ids", projects).query(Boolean.class).list();
        if (imported.contains(true)) return true;
        // The previous OA matching baseline may still reference a different project.
        return jdbc.sql("""
                SELECT %s FROM %s WHERE mapping_values->>'$.projectId' IN (:ids) LIMIT 1 FOR UPDATE
                """.formatted(key, sources)).param("ids", projects.stream().map(String::valueOf).toList())
                .query(Long.class).optional().isPresent();
    }

    List<Long> moveIssues(Move move) {
        return moveRows("t_issue", "integration_project_id", "", move);
    }

    List<Long> movePresalesSupports(Move move) {
        return moveRows("t_presales_support", "integration_project_id", "", move);
    }

    List<Task> lockTasks(List<Long> projects) {
        return jdbc.sql("""
                SELECT id,project_id,task_no FROM t_integration_task
                WHERE project_id IN (:projects) ORDER BY id FOR UPDATE
                """).param("projects", projects).query(Task.class).list();
    }

    void moveTask(Move move, long id, String number) {
        jdbc.sql("""
                UPDATE t_integration_task SET project_id=:target,task_no=:number,update_time=:now,version=version+1
                WHERE id=:id
                """).param("target", move.target()).param("number", number)
                .param("now", move.now()).param("id", id).update();
    }

    List<Device> lockDevices(List<Long> sources) {
        return jdbc.sql("""
                SELECT id,warranty_duration,warranty_unit,warranty_expires_on FROM t_installed_device
                WHERE project_id IN (:sources) ORDER BY id FOR UPDATE
                """).param("sources", sources).query(Device.class).list();
    }

    void moveDevice(Move move, long id, LocalDate expiry) {
        jdbc.sql("""
                UPDATE t_installed_device SET project_id=:target,warranty_expires_on=:expiry,
                       update_time=:now,version=version+1 WHERE id=:id
                """).param("target", move.target()).param("expiry", expiry)
                .param("now", move.now()).param("id", id).update();
    }

    List<Long> moveContacts(Move move) {
        return moveRows("t_integration_contact", "project_id", "", move);
    }

    List<Long> moveDocuments(Move move) {
        return moveRows("t_document", "target_id", TARGET, move);
    }

    private List<Long> moveRows(String table, String column, String filter, Move move) {
        var where = " WHERE " + filter + column + " IN (:sources)";
        var ids = jdbc.sql("SELECT id FROM " + table + where + " ORDER BY id FOR UPDATE")
                .param("sources", move.sources()).query(Long.class).list();
        if (!ids.isEmpty()) {
            jdbc.sql("UPDATE " + table + " SET " + column + "=:target,update_time=:now,version=version+1" + where)
                    .param("target", move.target()).param("now", move.now()).param("sources", move.sources()).update();
        }
        return ids;
    }

    List<Long> moveComments(Move move) {
        var comments = lockComments(move.sources());
        if (comments.isEmpty()) return List.of();
        var messages = lockMessages(move.sources());
        deleteMessages(move.sources());
        flattenReplies(move.sources());
        jdbc.sql("UPDATE t_comment SET target_id=:target,version=version+1 WHERE " + TARGET + "target_id IN (:sources)")
                .param("target", move.target()).param("sources", move.sources()).update();
        for (var comment : comments) {
            if (comment.depth() > 0) restoreReply(comment);
        }
        for (var message : messages) restoreMessage(move.target(), message);
        return comments.stream().map(Comment::id).sorted().toList();
    }

    private List<Comment> lockComments(List<Long> sources) {
        return jdbc.sql("""
                SELECT id,parent_id,root_id,depth FROM t_comment
                WHERE target_type='INTEGRATION_PROJECT' AND target_id IN (:sources)
                ORDER BY depth,id FOR UPDATE
                """).param("sources", sources).query(Comment.class).list();
    }

    private List<InboxMessage> lockMessages(List<Long> sources) {
        return jdbc.sql("""
                SELECT id,recipient_id,actor_id,comment_id,reason_mask,create_time,read_at
                FROM t_inbox_message WHERE target_type='INTEGRATION_PROJECT' AND target_id IN (:sources)
                ORDER BY id FOR UPDATE
                """).param("sources", sources).query(InboxMessage.class).list();
    }

    private void deleteMessages(List<Long> sources) {
        jdbc.sql("DELETE FROM t_inbox_message WHERE " + TARGET + "target_id IN (:sources)")
                .param("sources", sources).update();
    }

    private void flattenReplies(List<Long> sources) {
        jdbc.sql("""
                UPDATE t_comment SET parent_id=NULL,root_id=NULL,depth=0
                WHERE target_type='INTEGRATION_PROJECT' AND target_id IN (:sources) AND depth>0
                """).param("sources", sources).update();
    }

    private void restoreReply(Comment comment) {
        jdbc.sql("UPDATE t_comment SET parent_id=:parent,root_id=:root,depth=:depth WHERE id=:id")
                .param("parent", comment.parentId()).param("root", comment.rootId())
                .param("depth", comment.depth()).param("id", comment.id()).update();
    }

    private void restoreMessage(long target, InboxMessage message) {
        jdbc.sql("""
                INSERT INTO t_inbox_message(id,recipient_id,actor_id,target_type,target_id,comment_id,
                                            reason_mask,create_time,read_at)
                VALUES (:id,:recipient,:actor,'INTEGRATION_PROJECT',:target,:comment,:reason,:created,:read)
                """).param("id", message.id()).param("recipient", message.recipientId())
                .param("actor", message.actorId()).param("target", target).param("comment", message.commentId())
                .param("reason", message.reasonMask()).param("created", message.createTime())
                .param("read", message.readAt()).update();
    }

    void finish(Move move, String aliases) {
        jdbc.sql("DELETE FROM t_legacy_archive_number WHERE object_kind='PROJECT' AND object_id IN (:sources)")
                .param("sources", move.sources()).update();
        jdbc.sql("""
                UPDATE t_integration_project SET oa_customer_names=:aliases,update_time=:now,version=version+1
                WHERE id=:target
                """).param("aliases", aliases).param("now", move.now()).param("target", move.target()).update();
        jdbc.sql("DELETE FROM t_integration_project WHERE id IN (:sources)").param("sources", move.sources()).update();
    }

    record Move(long target, List<Long> sources, LocalDateTime now) {}
    record Task(long id, long projectId, String taskNo) {}
    record Device(long id, Integer warrantyDuration, WarrantyUnit warrantyUnit, LocalDate warrantyExpiresOn) {}
    private record Comment(long id, Long parentId, Long rootId, int depth) {}
    private record InboxMessage(long id, long recipientId, long actorId, long commentId, int reasonMask,
                                LocalDateTime createTime, LocalDateTime readAt) {}
}
