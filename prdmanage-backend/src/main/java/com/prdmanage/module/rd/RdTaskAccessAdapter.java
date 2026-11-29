package com.prdmanage.module.rd;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.module.access.ObjectAccessAdapter;
import com.prdmanage.module.access.TargetType;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
class RdTaskAccessAdapter implements ObjectAccessAdapter {
    private final RdTaskMapper tasks;
    private final RdTaskRelations relations;
    private final RdTaskLocks locks;
    private final BusinessClock clock;

    RdTaskAccessAdapter(RdTaskMapper tasks, RdTaskRelations relations, RdTaskLocks locks, BusinessClock clock) {
        this.tasks = tasks;
        this.relations = relations;
        this.locks = locks;
        this.clock = clock;
    }

    @Override
    public TargetType targetType() {
        return TargetType.RD_TASK;
    }

    @Override
    public Optional<Target> find(long targetId, Lock lock) {
        if (lock == Lock.SHARE) {
            locks.guardProjectTree();
            return tasks.state(targetId, "").flatMap(task -> {
                var project = locks.project(task.projectId());
                return tasks.state(targetId, " FOR SHARE").map(locked -> new Target(locked.name(), project.archived()));
            });
        }
        return tasks.find(targetId, clock.businessDate()).map(task -> new Target(task.name(), task.archived()));
    }

    @Override
    public List<Long> preferredUserIds(long targetId) {
        return relations.preferredUsers(targetId);
    }
}
