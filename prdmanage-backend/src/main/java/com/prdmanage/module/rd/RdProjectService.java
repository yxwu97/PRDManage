package com.prdmanage.module.rd;

import static com.prdmanage.module.access.TargetType.RD_PROJECT;
import static com.prdmanage.module.access.TargetType.RD_TASK;
import static com.prdmanage.module.rd.RdTypes.ProjectStatus.*;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.rd.RdProjectLocks.ProjectState;
import com.prdmanage.module.rd.RdTypes.Project;
import com.prdmanage.module.rd.RdTypes.ProjectMove;
import com.prdmanage.module.rd.RdTypes.ProjectStatus;
import com.prdmanage.module.rd.RdTypes.ProjectTransition;
import com.prdmanage.module.rd.RdTypes.ProjectWrite;
import com.prdmanage.module.system.OperationAudit;
import com.prdmanage.module.system.SystemLookups;
import com.prdmanage.module.system.permission.PermissionService;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class RdProjectService {
    private final RdProjectMapper projects;
    private final RdProjectLocks locks;
    private final ObjectAccessService access;
    private final SystemLookups lookups;
    private final OperationAudit audit;
    private final BusinessClock clock;
    private final RdCascadeDeleteService cascade;
    private final PermissionService permissions;

    RdProjectService(RdProjectMapper projects, RdProjectLocks locks, ObjectAccessService access,
                     SystemLookups lookups, OperationAudit audit, BusinessClock clock, RdCascadeDeleteService cascade,
                     PermissionService permissions) {
        this.projects = projects;
        this.locks = locks;
        this.access = access;
        this.lookups = lookups;
        this.audit = audit;
        this.clock = clock;
        this.cascade = cascade;
        this.permissions = permissions;
    }

    @Transactional(readOnly = true)
    public PageResult<Project> list(CurrentUser actor, RdProjectFilter filter, String sort, int pageNum, int pageSize) {
        long offset = RdQueries.offset(pageNum, pageSize);
        var query = filter.query(actor, access);
        return new PageResult<>(projects.list(query, RdProjectFilter.order(sort), offset, pageSize,
                access.scope(actor, RD_TASK, "t"), clock.businessDate(), mayEdit(actor)),
                projects.count(query), pageNum, pageSize);
    }

    @Transactional(readOnly = true)
    public Project detail(CurrentUser actor, long id) {
        readable(actor, id);
        return progressRow(actor, id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Project create(CurrentUser actor, ProjectWrite input) {
        String number = input.projectNo() == null ? "" : input.projectNo().strip().toUpperCase(Locale.ROOT);
        if (number.isBlank() || number.length() > 64) {
            throw RdChecks.field("projectNo", "请输入不超过 64 字符的项目编号");
        }
        Long parent = input.parentId();
        if (parent == null) {
            locks.guard(true);
        } else {
            locks.acquire(Set.of(parent), Set.of(parent), true).get(parent).requireUsable();
            readable(actor, parent);
        }
        long id = projects.insert(number, input, manager(input, null), clock.utcDateTime());
        record(actor, id, "CREATE");
        return progressRow(actor, id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Project update(CurrentUser actor, long id, ProjectWrite input) {
        var state = editable(actor, id, input.version());
        Project existing = row(id);
        if (input.projectNo() != null && !existing.projectNo().equals(input.projectNo().strip().toUpperCase(Locale.ROOT))) {
            throw RdChecks.field("projectNo", "项目编号创建后固定");
        }
        if (input.parentId() != null && !Objects.equals(input.parentId(), state.parentId())) {
            throw RdChecks.field("parentId", "请使用项目移动操作");
        }
        projects.update(id, input, manager(input, state.managerId()), clock.utcDateTime());
        Project updated = progressRow(actor, id);
        var summary = projectChange(state, updated)
                .put("nameBefore", existing.name()).put("nameAfter", updated.name())
                .put("managerIdBefore", Objects.toString(existing.managerId(), null))
                .put("managerIdAfter", Objects.toString(updated.managerId(), null))
                .put("projectTypeBefore", Objects.toString(existing.projectType(), null))
                .put("projectTypeAfter", Objects.toString(updated.projectType(), null))
                .put("developmentTypeBefore", Objects.toString(existing.developmentType(), null))
                .put("developmentTypeAfter", Objects.toString(updated.developmentType(), null))
                .put("projectSizeBefore", Objects.toString(existing.projectSize(), null))
                .put("projectSizeAfter", Objects.toString(updated.projectSize(), null))
                .put("plannedEndDateBefore", Objects.toString(existing.plannedEndDate(), null))
                .put("plannedEndDateAfter", Objects.toString(updated.plannedEndDate(), null))
                .put("descriptionChanged", !Objects.equals(existing.description(), updated.description()));
        audit.record(actor.id(), RD_PROJECT.name(), id, "UPDATE", summary);
        return updated;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Project move(CurrentUser actor, long id, ProjectMove input) {
        locks.guard(true);
        Set<Long> ids = new HashSet<>(Set.of(id));
        addIfPresent(ids, locks.parentId(id));
        addIfPresent(ids, input.parentId());
        Map<Long, ProjectState> states = locks.acquire(ids, ids, true);
        ProjectState project = states.get(id);
        readable(actor, id);
        RdChecks.version(input.version(), project.version());
        project.requireUsable();
        validateMove(actor, project, input.parentId(), states);
        projects.move(id, input.parentId(), project.version(), clock.utcDateTime());
        record(actor, id, "MOVE");
        return progressRow(actor, id);
    }

    private void validateMove(CurrentUser actor, ProjectState project, Long newParent, Map<Long, ProjectState> states) {
        if (project.parentId() != null) {
            states.get(project.parentId()).requireUsable();
        }
        if (newParent != null) {
            readable(actor, newParent);
            states.get(newParent).requireUsable();
        }
        for (Long parent = newParent; parent != null; parent = states.get(parent).parentId()) {
            if (parent == project.id()) {
                throw RdChecks.field("parentId", "项目不能移动到自身或后代");
            }
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Project transition(CurrentUser actor, long id, ProjectTransition input) {
        requireEdit(actor);
        var states = locks.acquire(Set.of(id), Set.of(id), false);
        var state = states.get(id);
        readable(actor, id);
        RdChecks.version(input.version(), state.version());
        switch (input.action()) {
            case ARCHIVE -> archive(actor, state);
            case RESTORE -> restore(state, states);
            case REOPEN -> {
                state.requireReopenable(states);
                projects.status(id, state.version(), IN_PROGRESS, state.startDate(), null, clock.utcDateTime());
            }
            default -> changeStatus(state, input);
        }
        var updated = progressRow(actor, id);
        audit.record(actor.id(), RD_PROJECT.name(), id, input.action().name(), projectChange(state, updated));
        return updated;
    }

    private void archive(CurrentUser actor, ProjectState state) {
        requireUnarchived(state);
        if (state.status() != CLOSED && (state.status() != NOT_STARTED
                || projects.openChildren(state.id()) || projects.openTasks(state.id()))) {
            throw RdChecks.conflict("当前项目状态或未完成记录不允许归档");
        }
        projects.archive(state.id(), state.version(), actor.id(), clock.utcDateTime());
    }

    private void restore(ProjectState state, Map<Long, ProjectState> states) {
        if (state.archivedAt() == null || state.parentId() != null && states.get(state.parentId()).archived()) {
            throw RdChecks.conflict("项目未直接归档或其上级仍处于归档状态");
        }
        projects.archive(state.id(), state.version(), null, clock.utcDateTime());
    }

    private void changeStatus(ProjectState state, ProjectTransition input) {
        requireUnarchived(state);
        LocalDate date = clock.businessDate();
        ProjectStatus next = switch (input.action()) {
            case START -> next(state, NOT_STARTED, IN_PROGRESS);
            case HOLD -> next(state, IN_PROGRESS, ON_HOLD);
            case RESUME -> next(state, ON_HOLD, IN_PROGRESS);
            case CLOSE -> close(state);
            default -> throw RdChecks.conflict("项目动作不受支持");
        };
        LocalDate start = input.action() == RdTypes.ProjectAction.START ? date : state.startDate();
        LocalDate end = next == CLOSED ? date : state.actualEndDate();
        projects.status(state.id(), state.version(), next, start, end, clock.utcDateTime());
    }

    private ProjectStatus close(ProjectState state) {
        if (state.status() != IN_PROGRESS && state.status() != ON_HOLD) {
            throw RdChecks.conflict("当前项目状态不允许关闭");
        }
        if (projects.openChildren(state.id()) || projects.openTasks(state.id())) {
            throw RdChecks.dependency("请先关闭子项目并完成或取消现有任务");
        }
        return CLOSED;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(CurrentUser actor, long id, long version) {
        var state = locks.acquire(Set.of(id), Set.of(id), true).get(id);
        readable(actor, id);
        RdChecks.version(version, state.version());
        requireUnarchived(state);
        if (projects.hasChildProjects(id)) {
            throw RdChecks.dependency("请先删除或移出子级研发项目");
        }
        if (projects.lockOaDependencies(id)) {
            throw RdChecks.dependency("项目关联 OA 同步数据，不能删除");
        }
        var project = row(id);
        var now = clock.utcDateTime();
        int unlinkedIssues = projects.unlinkIssues(id, now);
        int unlinkedPresales = projects.unlinkPresales(id, now);
        var records = cascade.deleteProjectRecords(id);
        projects.delete(id, version);
        var summary = JsonNodeFactory.instance.objectNode().put("projectNo", project.projectNo())
                .put("name", project.name()).put("taskCount", records.taskCount())
                .put("packageCount", records.packageCount()).put("unlinkedIssueCount", unlinkedIssues)
                .put("unlinkedPresalesCount", unlinkedPresales);
        audit.record(actor.id(), RD_PROJECT.name(), id, "DELETE", summary);
    }

    private ProjectState editable(CurrentUser actor, long id, Long version) {
        requireEdit(actor);
        var state = locks.acquire(Set.of(id), Set.of(id), false).get(id);
        readable(actor, id);
        RdChecks.version(version, state.version());
        state.requireUnarchived();
        return state;
    }

    private boolean mayEdit(CurrentUser actor) {
        return permissions.hasAction(actor, RD_PROJECT.name(), "EDIT");
    }

    private void requireEdit(CurrentUser actor) {
        if (!mayEdit(actor)) throw new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "无研发项目编辑权限");
    }

    private static com.fasterxml.jackson.databind.node.ObjectNode projectChange(ProjectState before, Project after) {
        return JsonNodeFactory.instance.objectNode()
                .put("statusBefore", before.status().name())
                .put("statusAfter", Objects.toString(after.status(), null))
                .put("startDateBefore", Objects.toString(before.startDate(), null))
                .put("startDateAfter", Objects.toString(after.startDate(), null))
                .put("actualEndDateBefore", Objects.toString(before.actualEndDate(), null))
                .put("actualEndDateAfter", Objects.toString(after.actualEndDate(), null))
                .put("versionBefore", Long.toString(before.version()))
                .put("versionAfter", Long.toString(after.version()));
    }

    private Long manager(ProjectWrite input, Long current) {
        Long manager = RdChecks.optionalId(input.managerId(), current, "managerId");
        if (manager != null && !manager.equals(current)) {
            lookups.requireActiveUser(manager, "managerId");
        }
        return manager;
    }

    private void readable(CurrentUser actor, long id) {
        access.requireReadable(actor, new ObjectKey(RD_PROJECT, id));
    }

    private Project row(long id) {
        return projects.find(id).orElseThrow(RdChecks::notFound);
    }

    private Project progressRow(CurrentUser actor, long id) {
        return projects.find(id, access.scope(actor, RD_TASK, "t"), clock.businessDate(), mayEdit(actor))
                .orElseThrow(RdChecks::notFound);
    }

    private void record(CurrentUser actor, long id, String action) {
        audit.record(actor.id(), RD_PROJECT.name(), id, action);
    }

    private static void requireUnarchived(ProjectState state) {
        if (state.archived()) {
            throw new ApiException(HttpStatus.CONFLICT, "OBJECT_ARCHIVED", "归档项目只读");
        }
    }

    private static ProjectStatus next(ProjectState state, ProjectStatus current, ProjectStatus target) {
        if (state.status() != current) {
            throw RdChecks.conflict("当前项目状态不允许该操作");
        }
        return target;
    }

    private static void addIfPresent(Set<Long> ids, Long id) {
        if (id != null) {
            ids.add(id);
        }
    }
}
