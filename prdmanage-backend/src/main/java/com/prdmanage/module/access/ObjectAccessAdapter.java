package com.prdmanage.module.access;

import java.util.List;
import java.util.Optional;

public interface ObjectAccessAdapter {

    TargetType targetType();

    /**
     * For SHARE, lock the fixed ancestor path and the target following the module's write protocol.
     * For NONE, use an ordinary read.
     */
    Optional<Target> find(long targetId, Lock lock);

    default List<Long> preferredUserIds(long targetId) {
        return List.of();
    }

    enum Lock {
        NONE, SHARE
    }

    record Target(String name, boolean archived) {
    }
}
