package com.prdmanage.module.presales;

import com.prdmanage.module.access.ObjectAccessAdapter;
import com.prdmanage.module.access.TargetType;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class PresalesAccessAdapter implements ObjectAccessAdapter {
    private final JdbcClient jdbc;
    private final PresalesRelations relations;

    PresalesAccessAdapter(JdbcClient jdbc, PresalesRelations relations) {
        this.jdbc = jdbc;
        this.relations = relations;
    }

    @Override
    public TargetType targetType() {
        return TargetType.PRESALES_SUPPORT;
    }

    @Override
    public Optional<Target> find(long targetId, Lock lock) {
        String sql = "SELECT title FROM t_presales_support WHERE id=:id" + (lock == Lock.SHARE ? " FOR SHARE" : "");
        return jdbc.sql(sql).param("id", targetId).query(String.class).optional().map(title -> new Target(title, false));
    }

    @Override
    public List<Long> preferredUserIds(long targetId) {
        return relations.preferredUsers(targetId);
    }
}
