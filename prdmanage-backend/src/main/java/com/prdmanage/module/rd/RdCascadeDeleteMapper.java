package com.prdmanage.module.rd;

import com.prdmanage.module.performance.review.ReviewSourceLock;

import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.rd.RdTaskMapper.DependencyRow;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class RdCascadeDeleteMapper {
    private final JdbcClient jdbc;

    RdCascadeDeleteMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Long> lockTasks(long projectId, Long packageId) {
        var sql = "SELECT id FROM t_rd_task WHERE project_id=:project";
        var query = jdbc.sql(sql + (packageId == null ? "" : " AND package_id=:package") + " ORDER BY id FOR UPDATE")
                .param("project", projectId);
        if (packageId != null) query.param("package", packageId);
        return query.query(Long.class).list();
    }

    List<Long> documents(TargetType type, Collection<Long> targets) {
        return target("SELECT id FROM t_document WHERE target_type=:type AND target_id IN (:targets) ORDER BY id FOR UPDATE",
                type, targets).query(Long.class).list();
    }

    List<Long> documentFiles(List<Long> ids) {
        return byIds("SELECT file_id FROM t_document_version WHERE document_id IN (:ids)", ids)
                .query(Long.class).list();
    }

    void deleteDocumentRequests(List<Long> ids) {
        byIds("DELETE FROM t_document_request WHERE document_id IN (:ids)", ids).update();
    }

    void clearDocumentCurrentVersions(List<Long> ids) {
        byIds("UPDATE t_document SET current_version_id=NULL WHERE id IN (:ids)", ids).update();
    }

    void deleteDocumentVersions(List<Long> ids) {
        byIds("DELETE FROM t_document_version WHERE document_id IN (:ids)", ids).update();
    }

    void deleteDocuments(List<Long> ids) {
        byIds("DELETE FROM t_document WHERE id IN (:ids)", ids).update();
    }

    List<Long> comments(TargetType type, Collection<Long> targets) {
        return target("SELECT id FROM t_comment WHERE target_type=:type AND target_id IN (:targets) ORDER BY id FOR UPDATE",
                type, targets).query(Long.class).list();
    }

    List<Long> commentFiles(List<Long> ids) {
        return byIds("SELECT file_id FROM t_comment_attachment WHERE comment_id IN (:ids)", ids)
                .query(Long.class).list();
    }

    void deleteInboxMessages(List<Long> ids) {
        byIds("DELETE FROM t_inbox_message WHERE comment_id IN (:ids)", ids).update();
    }

    void deleteCommentMentions(List<Long> ids) {
        byIds("DELETE FROM t_comment_mention WHERE comment_id IN (:ids)", ids).update();
    }

    void deleteCommentAttachments(List<Long> ids) {
        byIds("DELETE FROM t_comment_attachment WHERE comment_id IN (:ids)", ids).update();
    }

    void flattenReplies(List<Long> ids) {
        byIds("UPDATE t_comment SET parent_id=NULL, root_id=NULL, depth=0 WHERE id IN (:ids) AND depth>0",
                ids).update();
    }

    void deleteComments(List<Long> ids) {
        byIds("DELETE FROM t_comment WHERE id IN (:ids)", ids).update();
    }

    List<Long> taskFiles(Collection<Long> ids) {
        return byIds("SELECT file_id FROM t_rd_task_attachment WHERE task_id IN (:ids)", ids).query(Long.class).list();
    }

    void deleteTaskAttachments(Collection<Long> ids) {
        byIds("DELETE FROM t_rd_task_attachment WHERE task_id IN (:ids)", ids).update();
    }

    void deleteTaskParticipants(Collection<Long> ids) {
        ReviewSourceLock.rd(jdbc, ids);
        byIds("DELETE FROM t_rd_task_participant WHERE task_id IN (:ids)", ids).update();
    }

    void deleteTasks(Collection<Long> ids) {
        ReviewSourceLock.rd(jdbc, ids);
        byIds("DELETE FROM t_rd_task WHERE id IN (:ids)", ids).update();
    }

    List<DependencyRow> remainingDependents(Collection<Long> projectIds) {
        return byIds("""
                SELECT id,predecessor_task_ids FROM t_rd_task
                WHERE project_id IN (:ids) AND predecessor_task_ids<>'0'
                ORDER BY id FOR UPDATE
                """, projectIds).query(DependencyRow.class).list();
    }

    void replacePredecessors(long id, String predecessorIds, LocalDateTime now) {
        ReviewSourceLock.rd(jdbc, id);
        jdbc.sql("""
                UPDATE t_rd_task SET predecessor_task_ids=:predecessorIds, update_time=:now, version=version+1
                WHERE id=:id
                """).param("id", id).param("predecessorIds", predecessorIds).param("now", now).update();
    }

    int deleteProjectPackages(long projectId) {
        return jdbc.sql("DELETE FROM t_rd_task_package WHERE project_id=:project").param("project", projectId).update();
    }

    void deleteProjectMembers(long projectId) {
        jdbc.sql("DELETE FROM t_rd_project_member WHERE project_id=:project").param("project", projectId).update();
    }

    private JdbcClient.StatementSpec byIds(String sql, Collection<Long> ids) {
        return jdbc.sql(sql).param("ids", ids);
    }

    private JdbcClient.StatementSpec target(String sql, TargetType type, Collection<Long> targets) {
        return jdbc.sql(sql).param("type", type.name()).param("targets", targets);
    }
}
