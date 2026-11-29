package com.prdmanage.module.document;

import com.prdmanage.module.access.CollaborationDependencyProbe;
import com.prdmanage.module.access.ObjectKey;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class DocumentDependencyProbe implements CollaborationDependencyProbe {

    private final JdbcClient jdbc;

    DocumentDependencyProbe(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean hasDependency(ObjectKey target) {
        return jdbc.sql("""
                SELECT id FROM t_document WHERE target_type=:type AND target_id=:target LIMIT 1 FOR SHARE
                """).param("type", target.targetType().name()).param("target", target.targetId())
                .query(Long.class).optional().isPresent();
    }
}
