package com.prdmanage.module.inbox;

import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.inbox.InboxTypes.Row;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class InboxMapper {
    private static final String SELECT = """
            SELECT m.id,m.actor_id,a.display_name AS actor_name,m.reason_mask,m.target_type,m.target_id,
                   m.comment_id,m.create_time,m.read_at
            FROM t_inbox_message m JOIN t_user a ON a.id=m.actor_id
            WHERE m.recipient_id=:recipient
            """;
    private final JdbcClient jdbc;

    InboxMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Row> list(long recipient, boolean unreadOnly, long offset, int limit) {
        String sql = SELECT + (unreadOnly ? " AND m.read_at IS NULL" : "") +
                " ORDER BY m.create_time DESC,m.id DESC LIMIT :limit OFFSET :offset";
        return jdbc.sql(sql).param("recipient", recipient).param("limit", limit).param("offset", offset)
                .query(Row.class).list();
    }

    int count(long recipient, boolean unread) {
        String sql = "SELECT COUNT(*) FROM t_inbox_message WHERE recipient_id=:recipient"
                + (unread ? " AND read_at IS NULL" : "");
        return jdbc.sql(sql).param("recipient", recipient).query(Integer.class).single();
    }

    Optional<Row> detail(long recipient, long id) {
        return jdbc.sql(SELECT + " AND m.id=:id").param("recipient", recipient).param("id", id)
                .query(Row.class).optional();
    }

    void markRead(long recipient, long id, LocalDateTime at) {
        jdbc.sql("""
                UPDATE t_inbox_message SET read_at=:now WHERE recipient_id=:recipient AND id=:id AND read_at IS NULL
                """).param("recipient", recipient).param("id", id).param("now", at).update();
    }

    void merge(long recipient, long actor, ObjectKey target, long comment, int reason, LocalDateTime at) {
        jdbc.sql("""
                INSERT INTO t_inbox_message (recipient_id,actor_id,target_type,target_id,comment_id,reason_mask,create_time)
                VALUES (:recipient,:actor,:type,:target,:comment,:reason,:now)
                ON DUPLICATE KEY UPDATE reason_mask=reason_mask | :reason
                """).param("recipient", recipient).param("actor", actor).param("type", target.targetType().name())
                .param("target", target.targetId()).param("comment", comment).param("reason", reason)
                .param("now", at).update();
    }
}
