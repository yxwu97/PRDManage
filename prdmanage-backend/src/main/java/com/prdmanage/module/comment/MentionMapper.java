package com.prdmanage.module.comment;

import com.prdmanage.module.system.SystemDtos.UserOption;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class MentionMapper {
    private static final String USER_DEPARTMENT = " FROM t_user u JOIN t_department d ON d.id=u.department_id ";
    private static final String ACTIVE_CANDIDATES = """
            WHERE u.status='ACTIVE'
              AND (u.display_name LIKE :pattern ESCAPE '!' OR LOWER(u.user_no) LIKE LOWER(:pattern) ESCAPE '!')
            """;
    private final JdbcClient jdbc;

    MentionMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Map<Long, String> snapshots(long comment) {
        return jdbc.sql("""
                SELECT mentioned_user_id,display_name_snapshot
                FROM t_comment_mention WHERE comment_id=:comment
                """).param("comment", comment).query((row, index) -> new Name(
                row.getLong("mentioned_user_id"), row.getString("display_name_snapshot"))).list().stream()
                .collect(Collectors.toMap(Name::id, Name::name));
    }

    Map<Long, String> lockActiveNames(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return jdbc.sql("""
                SELECT id,display_name FROM t_user
                WHERE id IN (:ids) AND status='ACTIVE' ORDER BY id FOR SHARE
                """).param("ids", ids).query((row, index) -> new Name(
                row.getLong("id"), row.getString("display_name"))).list().stream()
                .collect(Collectors.toMap(Name::id, Name::name));
    }

    void sync(long comment, Map<Long, String> previous, Map<Long, String> current, LocalDateTime now) {
        List<Long> removed = previous.keySet().stream().filter(id -> !current.containsKey(id)).toList();
        if (!removed.isEmpty()) {
            jdbc.sql("""
                    DELETE FROM t_comment_mention WHERE comment_id=:comment AND mentioned_user_id IN (:removed)
                    """).param("comment", comment).param("removed", removed).update();
        }
        current.forEach((id, name) -> {
            if (!previous.containsKey(id)) {
                insert(comment, id, name, now);
            }
        });
    }

    private void insert(long comment, long user, String name, LocalDateTime now) {
        jdbc.sql("""
                INSERT INTO t_comment_mention (comment_id,mentioned_user_id,display_name_snapshot,create_time)
                VALUES (:comment,:user,:name,:now)
                """).param("comment", comment).param("user", user).param("name", name).param("now", now).update();
    }

    int countCandidates(String pattern) {
        return jdbc.sql("SELECT COUNT(*) " + USER_DEPARTMENT + ACTIVE_CANDIDATES)
                .param("pattern", pattern).query(Integer.class).single();
    }

    List<UserOption> candidates(String pattern, String preferredIds, long offset, int limit) {
        String sql = """
                SELECT u.id AS user_id,u.display_name,u.user_no,d.name AS department_name,u.status
                """ + USER_DEPARTMENT + """
                LEFT JOIN JSON_TABLE(:preferred,'$[*]' COLUMNS(
                    preferred_order FOR ORDINALITY,user_id BIGINT PATH '$'
                )) AS rank_order ON rank_order.user_id=u.id
                """ + ACTIVE_CANDIDATES + """
                ORDER BY rank_order.preferred_order IS NULL,rank_order.preferred_order,u.display_name,u.id
                LIMIT :limit OFFSET :offset
                """;
        return jdbc.sql(sql).param("preferred", preferredIds).param("pattern", pattern)
                .param("limit", limit).param("offset", offset).query(UserOption.class).list();
    }

    private record Name(long id, String name) {
    }
}
