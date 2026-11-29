package com.prdmanage.module.access;

import java.util.Objects;

public record ObjectKey(TargetType targetType, long targetId) {

    public ObjectKey {
        Objects.requireNonNull(targetType);
        if (targetId <= 0) {
            throw new IllegalArgumentException("目标 ID 必须为正数");
        }
    }
}
