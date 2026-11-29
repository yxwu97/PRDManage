package com.prdmanage.module.access;

import com.prdmanage.common.CurrentUser;
import java.util.Map;

public interface ObjectScopePolicy {

    boolean mayRead(CurrentUser actor, ObjectKey target);

    SqlScope scope(CurrentUser actor, TargetType type, String tableAlias);

    record SqlScope(String predicate, Map<String, ?> parameters) {

        public SqlScope {
            parameters = Map.copyOf(parameters);
        }
    }
}
