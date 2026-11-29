package com.prdmanage.module.rd;

import com.prdmanage.module.access.ObjectAccessAdapter;
import com.prdmanage.module.access.TargetType;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
class RdProjectAccessAdapter implements ObjectAccessAdapter {
    private final RdProjectMapper projects;
    private final RdProjectLocks locks;

    RdProjectAccessAdapter(RdProjectMapper projects, RdProjectLocks locks) {
        this.projects = projects;
        this.locks = locks;
    }

    @Override
    public TargetType targetType() {
        return TargetType.RD_PROJECT;
    }

    @Override
    public Optional<Target> find(long targetId, Lock lock) {
        if (lock == Lock.SHARE) {
            var project = locks.acquire(Set.of(targetId), Set.of(), false).get(targetId);
            return Optional.of(new Target(project.name(), project.archived()));
        }
        return projects.find(targetId).map(project -> new Target(project.name(), project.archived()));
    }

    @Override
    public List<Long> preferredUserIds(long targetId) {
        return projects.preferredUsers(targetId);
    }
}
