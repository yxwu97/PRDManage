package com.prdmanage.module.access;

import com.prdmanage.common.CurrentUser;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
class InitialObjectScopePolicy implements ObjectScopePolicy {

    @Override
    public boolean mayRead(CurrentUser actor, ObjectKey target) {
        return actor != null;
    }

    @Override
    public SqlScope scope(CurrentUser actor, TargetType type, String tableAlias) {
        return new SqlScope(actor == null ? "1 = 0" : "1 = 1", Map.of());
    }
}
