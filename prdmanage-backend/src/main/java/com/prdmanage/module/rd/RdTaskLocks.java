package com.prdmanage.module.rd;

import com.prdmanage.module.rd.RdProjectLocks.ProjectState;
import com.prdmanage.module.rd.RdTaskMapper.LockedTask;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
class RdTaskLocks {
    private final RdProjectLocks projects;
    private final RdTaskPackageMapper packages;
    private final RdTaskMapper tasks;

    RdTaskLocks(RdProjectLocks projects, RdTaskPackageMapper packages, RdTaskMapper tasks) {
        this.projects = projects;
        this.packages = packages;
        this.tasks = tasks;
    }

    void guardProjectTree() {
        projects.guard(false);
    }

    ProjectState project(long projectId) {
        return projects.acquire(Set.of(projectId), Set.of(), false).get(projectId);
    }

    ProjectState projectExclusive(long projectId) {
        return projectsExclusive(Set.of(projectId)).get(projectId);
    }

    Map<Long, ProjectState> projectsExclusive(Collection<Long> projectIds) {
        return projects.acquire(projectIds, Set.copyOf(projectIds), false);
    }

    LockedTask current(LockedTask expected) {
        var task = tasks.state(expected.id(), " FOR UPDATE").orElseThrow(RdChecks::notFound);
        if (task.projectId() != expected.projectId() || !Objects.equals(task.packageId(), expected.packageId())
                || !Objects.equals(task.sourceIssueId(), expected.sourceIssueId())) {
            throw RdChecks.versionConflict();
        }
        return task;
    }

    LocalDate packages(long projectId, Long oldId, Long newId) {
        LocalDate due = null;
        for (long id : ordered(oldId, newId)) {
            var pack = packages.lock(projectId, id, false)
                    .orElseThrow(() -> RdChecks.field("packageId", "任务包必须属于当前项目"));
            if (Objects.equals(id, newId)) {
                due = pack.dueDate();
            }
        }
        return due;
    }

    void sources(long projectId, Long oldId, Long newId) {
        for (long id : ordered(oldId, newId)) {
            var source = tasks.lockSource(id)
                    .orElseThrow(() -> RdChecks.field("sourceIssueId", "来源工单不存在"));
            if (Objects.equals(id, newId) && !Objects.equals(source.rdProjectId(), projectId)) {
                throw RdChecks.field("sourceIssueId", "来源工单必须关联当前研发项目");
            }
        }
    }

    private static List<Long> ordered(Long oldId, Long newId) {
        return Arrays.stream(new Long[]{oldId, newId}).filter(Objects::nonNull).distinct().sorted().toList();
    }
}
