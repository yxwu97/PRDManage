package com.prdmanage.module.access;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class CommentDependencyProbe implements CollaborationDependencyProbe {

    private final JdbcClient jdbc;

    CommentDependencyProbe(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean hasDependency(ObjectKey target) {
        return jdbc.sql("""
                SELECT id FROM t_comment
                WHERE target_type = :type AND target_id = :id LIMIT 1 FOR SHARE
                """).param("type", target.targetType().name()).param("id", target.targetId())
                .query(Long.class).optional().isPresent();
    }
}
