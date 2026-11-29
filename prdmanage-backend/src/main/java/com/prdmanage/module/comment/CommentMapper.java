package com.prdmanage.module.comment;

import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.comment.CommentTypes.Attachment;
import com.prdmanage.module.comment.CommentTypes.State;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class CommentMapper {
    private static final String SELECT_VIEW = """
            SELECT c.id,c.parent_id,c.root_id,c.depth,c.author_id,c.body,c.state,c.version,
                   c.create_time,c.update_time,a.user_no AS author_number,a.display_name AS author_name,
                   p.author_id AS parent_author_id,pa.user_no AS parent_author_number,
                   pa.display_name AS parent_author_name,
                   (SELECT COUNT(*) FROM t_comment child WHERE child.target_type=c.target_type
                    AND child.target_id=c.target_id AND child.parent_id=c.id) AS reply_count
            FROM t_comment c JOIN t_user a ON a.id=c.author_id
            LEFT JOIN t_comment p ON p.id=c.parent_id
            LEFT JOIN t_user pa ON pa.id=p.author_id
            WHERE c.target_type=:type AND c.target_id=:target
            """;
    private final JdbcClient jdbc;

    CommentMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Row> view(ObjectKey target, long id) {
        return target(jdbc.sql(SELECT_VIEW + " AND c.id=:id"), target)
                .param("id", id).query(Row.class).optional();
    }

    List<Row> list(ObjectKey target, Long parent, ThreadCursor.Position boundary, int limit) {
        String order = parent == null ? "DESC" : "ASC";
        String op = parent == null ? "<" : ">";
        String sql = SELECT_VIEW + (parent == null ? " AND c.parent_id IS NULL" : " AND c.parent_id=:parent");
        if (boundary != null) {
            sql += " AND (c.create_time " + op + " :created OR (c.create_time=:created AND c.id " + op + " :id))";
        }
        sql += " ORDER BY c.create_time " + order + ", c.id " + order + " LIMIT :limit";
        var query = target(jdbc.sql(sql), target).param("limit", limit);
        if (parent != null) {
            query.param("parent", parent);
        }
        if (boundary != null) {
            query.param("created", boundary.created()).param("id", boundary.id());
        }
        return query.query(Row.class).list();
    }

    Map<Long, List<Attachment>> attachments(List<Long> commentIds) {
        if (commentIds.isEmpty()) return Map.of();
        return jdbc.sql("""
                SELECT a.comment_id,f.id AS file_id,f.original_name,f.media_type,f.size_bytes,a.create_time
                FROM t_comment_attachment a JOIN t_file f ON f.id=a.file_id
                JOIN t_comment c ON c.id=a.comment_id AND c.state='ACTIVE'
                WHERE a.comment_id IN (:comments) AND f.state='BOUND' AND f.upload_purpose='COMMENT_ATTACHMENT'
                ORDER BY a.comment_id,a.file_id
                """).param("comments", commentIds).query(AttachmentRow.class).list().stream()
                .collect(Collectors.groupingBy(AttachmentRow::commentId,
                        Collectors.mapping(AttachmentRow::attachment, Collectors.toList())));
    }

    Optional<Repeat> repeated(long author, byte[] request) {
        return jdbc.sql("""
                SELECT id,target_type,target_id,request_digest FROM t_comment
                WHERE author_id=:author AND client_request_id=:request
                """).param("author", author).param("request", request).query(Repeat.class).optional();
    }

    Locked lock(ObjectKey target, long id) {
        return target(jdbc.sql("""
                SELECT id,parent_id,root_id,depth,author_id,state,version FROM t_comment
                WHERE target_type=:type AND target_id=:target AND id=:id FOR UPDATE
                """), target).param("id", id).query(Locked.class).optional().orElseThrow(CommentErrors::notFound);
    }

    long insert(ObjectKey target, NewComment comment) {
        var key = new GeneratedKeyHolder();
        target(jdbc.sql("""
                INSERT INTO t_comment (target_type,target_id,parent_id,root_id,depth,author_id,body,state,
                                       client_request_id,request_digest,create_time,update_time)
                VALUES (:type,:target,:parent,:root,:depth,:author,:body,'ACTIVE',:request,:digest,:now,:now)
                """), target).param("parent", comment.parentId()).param("root", comment.rootId())
                .param("depth", comment.depth()).param("author", comment.authorId())
                .param("body", comment.body()).param("request", comment.requestId())
                .param("digest", comment.digest()).param("now", comment.now()).update(key, "id");
        return key.getKey().longValue();
    }

    void edit(long id, long version, String body, LocalDateTime now) {
        int updates = jdbc.sql("""
                UPDATE t_comment SET body=:body,update_time=:now,version=version+1
                WHERE id=:id AND version=:version
                """).param("id", id).param("version", version).param("body", body).param("now", now).update();
        requireVersion(updates);
    }

    void remove(long id, long version, long actor, LocalDateTime now) {
        int updates = jdbc.sql("""
                UPDATE t_comment SET state='REMOVED',body=JSON_ARRAY(),removed_by=:actor,removed_at=:now,
                                     update_time=:now,version=version+1
                WHERE id=:id AND version=:version
                """).param("id", id).param("version", version).param("actor", actor).param("now", now).update();
        requireVersion(updates);
    }

    private static void requireVersion(int updates) {
        if (updates != 1) {
            throw CommentErrors.versionConflict();
        }
    }

    private static JdbcClient.StatementSpec target(JdbcClient.StatementSpec statement, ObjectKey target) {
        return statement.param("type", target.targetType().name()).param("target", target.targetId());
    }

    record Row(long id, Long parentId, Long rootId, int depth, long authorId, String body, State state,
               long version, LocalDateTime createTime, LocalDateTime updateTime, String authorNumber,
               String authorName, Long parentAuthorId, String parentAuthorNumber, String parentAuthorName,
               int replyCount) {
    }

    record Locked(long id, Long parentId, Long rootId, int depth, long authorId, State state, long version) {
    }

    private record AttachmentRow(long commentId, long fileId, String originalName, String mediaType,
                                 long sizeBytes, LocalDateTime createTime) {
        Attachment attachment() {
            return new Attachment(fileId, originalName, mediaType, sizeBytes, createTime);
        }
    }

    record Repeat(long id, TargetType targetType, long targetId, byte[] requestDigest) {
    }

    record NewComment(Long parentId, Long rootId, int depth, long authorId, String body, byte[] requestId,
                      byte[] digest, LocalDateTime now) {
    }
}
