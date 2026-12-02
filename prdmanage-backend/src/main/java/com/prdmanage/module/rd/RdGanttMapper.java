package com.prdmanage.module.rd;

import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.rd.RdTypes.Task;
import com.prdmanage.module.rd.RdTypes.TaskPackage;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Repository;

@Repository
class RdGanttMapper {
    private final RdTaskPackageMapper packages;
    private final RdTaskMapper tasks;

    RdGanttMapper(RdTaskPackageMapper packages, RdTaskMapper tasks) {
        this.packages = packages;
        this.tasks = tasks;
    }

    List<TaskPackage> packages(long projectId, Long packageId, SqlScope scope) {
        return packages.gantt(projectId, packageId, scope);
    }

    List<Task> tasks(RdQueries query, LocalDate date, SqlScope predecessorScope) {
        return tasks.enrich(tasks.listAll(query, date), predecessorScope);
    }
}
