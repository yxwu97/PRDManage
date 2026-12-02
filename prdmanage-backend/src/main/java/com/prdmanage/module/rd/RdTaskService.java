package com.prdmanage.module.rd;

import static com.prdmanage.module.access.TargetType.ISSUE;
import static com.prdmanage.module.access.TargetType.RD_PROJECT;
import static com.prdmanage.module.access.TargetType.RD_TASK;
import static com.prdmanage.module.rd.RdTypes.TaskStatus.*;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.file.FileBindingService;
import com.prdmanage.module.file.UploadPurpose;
import com.prdmanage.module.rd.RdProjectLocks.ProjectState;
import com.prdmanage.module.rd.RdTaskMapper.LockedTask;
import com.prdmanage.module.rd.RdTaskMapper.TaskLinks;
import com.prdmanage.module.rd.RdTaskMapper.TaskSchedule;
import com.prdmanage.module.rd.RdTypes.ActiveTaskSummary;
import com.prdmanage.module.rd.RdTypes.SortOrderWrite;
import com.prdmanage.module.rd.RdTypes.Task;
import com.prdmanage.module.rd.RdTypes.TaskDeleteItem;
import com.prdmanage.module.rd.RdTypes.TaskDetail;
import com.prdmanage.module.rd.RdTypes.TaskStatus;
import com.prdmanage.module.rd.RdTypes.TaskTransition;
import com.prdmanage.module.rd.RdTypes.TaskWrite;
import com.prdmanage.module.rd.RdTypes.UnpackagedTaskSummary;
import com.prdmanage.module.sequence.NumberSequenceService;
import com.prdmanage.module.sequence.SequenceKey;
import com.prdmanage.module.system.OperationAudit;
import com.prdmanage.module.system.SystemLookups;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class RdTaskService {
    private final RdTaskMapper tasks;
    private final RdTaskRelations relations;
    private final RdTaskLocks locks;
    private final ObjectAccessService access;
    private final FileBindingService files;
    private final NumberSequenceService sequences;
    private final SystemLookups lookups;
    private final OperationAudit audit;
    private final BusinessClock clock;
    private final int superOverdueDays;
    private final TransactionTemplate writes;
    private final RdTaskPredecessors predecessors;
    private final RdCascadeDeleteService cascade;
    private final RdTaskSummaryMapper summaries;

    RdTaskService(RdTaskMapper tasks, RdTaskRelations relations, RdTaskLocks locks, ObjectAccessService access,
                  FileBindingService files, NumberSequenceService sequences, SystemLookups lookups,
                  OperationAudit audit, BusinessClock clock, TransactionTemplate transaction,
                  RdTaskPredecessors predecessors, RdCascadeDeleteService cascade, RdTaskSummaryMapper summaries,
                  @Value("${prdmanage.cockpit.issue-super-overdue-days}") int superOverdueDays) {
        this.tasks = tasks;
        this.relations = relations;
        this.locks = locks;
        this.access = access;
        this.files = files;
        this.sequences = sequences;
        this.lookups = lookups;
        this.audit = audit;
        this.clock = clock;
        this.superOverdueDays = superOverdueDays;
        this.predecessors = predecessors;
        this.cascade = cascade;
        this.summaries = summaries;
        this.writes = new TransactionTemplate(transaction.getTransactionManager());
        writes.setIsolationLevel(TransactionTemplate.ISOLATION_READ_COMMITTED);
    }

    @Transactional(readOnly = true)
    public PageResult<Task> list(CurrentUser actor, RdTaskFilter filter, String sort, int pageNum, int pageSize) {
        if (filter.projectId() != null) {
            access.requireReadable(actor, new ObjectKey(RD_PROJECT, filter.projectId()));
        }
        long offset = RdQueries.offset(pageNum, pageSize);
        var businessDate = clock.businessDate();
        var query = filter.query(actor, access, businessDate, superOverdueDays);
        var rows = tasks.list(query, RdTaskFilter.order(sort, filter.includeArchived()), offset, pageSize, businessDate);
        var items = tasks.enrich(rows, access.scope(actor, RD_TASK, "predecessor"));
        return new PageResult<>(items, tasks.count(query), pageNum, pageSize);
    }

    @Transactional(readOnly = true)
    public ActiveTaskSummary activeSummary(CurrentUser actor) {
        return summaries.activeSummary(access.scope(actor, RD_PROJECT, "p"),
                access.scope(actor, RD_TASK, "t"), clock.businessDate());
    }

    @Transactional(readOnly = true)
    public UnpackagedTaskSummary unpackagedSummary(CurrentUser actor, long projectId) {
        access.requireReadable(actor, new ObjectKey(RD_PROJECT, projectId));
        return summaries.unpackagedSummary(projectId, access.scope(actor, RD_TASK, "t"));
    }

    @Transactional(readOnly = true)
    public TaskDetail detail(CurrentUser actor, long id) {
        readable(actor, id);
        return row(actor, id);
    }

    public TaskDetail create(CurrentUser actor, long projectId, TaskWrite input) {
        access.requireReadable(actor, new ObjectKey(RD_PROJECT, projectId));
        RdChecks.plannedDates(input.plannedStartDate(), input.plannedEndDate());
        TaskLinks links = TaskLinks.read(input, null);
        RdChecks.text(input.description(), "description");
        String number = sequences.next(SequenceKey.RD_TASK);
        return writes.execute(transaction -> insert(actor, projectId, input, links, number));
    }

    private TaskDetail insert(CurrentUser actor, long projectId, TaskWrite input, TaskLinks links, String number) {
        locks.projectExclusive(projectId).requireUsable();
        var dueDate = locks.packages(projectId, null, links.packageId());
        locks.sources(projectId, null, links.sourceId());
        deadline(number, NOT_STARTED, dueDate, input.plannedEndDate());
        priority(links.priorityId(), null);
        int order = input.sortOrder() == null ? tasks.nextSortOrder(projectId) : input.sortOrder();
        var schedule = new TaskSchedule(order, predecessors.validate(projectId, null, input.predecessorTaskIds()));
        long id = tasks.insert(projectId, number, input, links, schedule, clock.utcDateTime());
        replaceRelations(actor, projectId, id, input);
        audit.record(actor.id(), RD_TASK.name(), id, "CREATE");
        return row(actor, id);
    }

    public TaskDetail update(CurrentUser actor, long id, TaskWrite input) {
        LockedTask prior = beforeWrite(actor, id, input.version());
        RdChecks.plannedDates(input.plannedStartDate(), input.plannedEndDate());
        TaskLinks links = TaskLinks.read(input, prior);
        return writes.execute(transaction -> edit(actor, prior, input, links));
    }

    private TaskDetail edit(CurrentUser actor, LockedTask prior, TaskWrite input, TaskLinks links) {
        long projectId = prior.projectId();
        locks.projectExclusive(projectId).requireUsable();
        var dueDate = locks.packages(projectId, prior.packageId(), links.packageId());
        locks.sources(projectId, prior.sourceIssueId(), links.sourceId());
        LockedTask task = locks.current(prior);
        RdChecks.version(input.version(), task.version());
        deadline(task.taskNo(), task.status(), dueDate, input.plannedEndDate());
        priority(links.priorityId(), task.priorityItemId());
        tasks.update(task.id(), input, links, schedule(input, task), clock.utcDateTime());
        replaceRelations(actor, projectId, task.id(), input);
        audit.record(actor.id(), RD_TASK.name(), task.id(), "UPDATE");
        return row(actor, task.id());
    }

    private TaskSchedule schedule(TaskWrite input, LockedTask task) {
        int order = input.sortOrder() == null ? task.sortOrder() : input.sortOrder();
        String prior = task.predecessorTaskIds();
        String requested = input.predecessorTaskIds();
        String references = requested == null || requested.equals(prior)
                ? prior : predecessors.validate(task.projectId(), task.id(), requested);
        return new TaskSchedule(order, references);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Task updateSortOrder(CurrentUser actor, long id, SortOrderWrite input) {
        LockedTask prior = beforeWrite(actor, id, input.version());
        locks.projectExclusive(prior.projectId()).requireUsable();
        readable(actor, id);
        LockedTask task = locks.current(prior);
        RdChecks.version(input.version(), task.version());
        if (input.sortOrder() != task.sortOrder()) {
            tasks.updateSortOrder(id, task.version(), input.sortOrder(), clock.utcDateTime());
            audit.record(actor.id(), RD_TASK.name(), id, "UPDATE_SORT_ORDER");
        }
        return loadTask(actor, id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int delete(CurrentUser actor, List<TaskDeleteItem> items) {
        var planned = new TreeMap<Long, LockedTask>();
        for (var item : items) {
            if (planned.containsKey(item.id())) {
                throw RdChecks.field("items", "同一任务不能重复选择");
            }
            planned.put(item.id(), beforeWrite(actor, item.id(), item.version()));
        }
        var projectIds = planned.values().stream().map(LockedTask::projectId).collect(Collectors.toSet());
        var projects = locks.projectsExclusive(projectIds);
        planned.forEach((id, prior) -> {
            projects.get(prior.projectId()).requireUnarchived();
            readable(actor, id);
            RdChecks.version(prior.version(), locks.current(prior).version());
        });
        cascade.deleteTaskRecords(planned.keySet(), projectIds);
        planned.keySet().forEach(id -> audit.record(actor.id(), RD_TASK.name(), id, "DELETE"));
        return planned.size();
    }

    public TaskDetail transition(CurrentUser actor, long id, TaskTransition input) {
        LockedTask prior = beforeWrite(actor, id, input.version());
        return writes.execute(transaction -> changeStatus(actor, prior, input));
    }

    private TaskDetail changeStatus(CurrentUser actor, LockedTask prior, TaskTransition input) {
        var project = locks.project(prior.projectId());
        project.requireUsable();
        locks.packages(prior.projectId(), prior.packageId(), prior.packageId());
        locks.sources(prior.projectId(), prior.sourceIssueId(), prior.sourceIssueId());
        var task = locks.current(prior);
        RdChecks.version(input.version(), task.version());
        TaskStatus status = nextStatus(project, task, input);
        LocalDate businessDate = clock.businessDate();
        LocalDate start = input.action() == RdTypes.TaskAction.START ? businessDate : task.actualStartDate();
        LocalDate end = input.action() == RdTypes.TaskAction.COMPLETE ? businessDate : task.actualEndDate();
        tasks.transition(task, status, start, end, input.deliverable(), clock.utcDateTime());
        audit.record(actor.id(), RD_TASK.name(), task.id(), input.action().name());
        return row(actor, task.id());
    }

    private TaskStatus nextStatus(ProjectState project, LockedTask task, TaskTransition input) {
        return switch (input.action()) {
            case START -> start(project, task);
            case HOLD -> changeProgress(task, IN_PROGRESS, ON_HOLD);
            case RESUME -> changeProgress(task, ON_HOLD, IN_PROGRESS);
            case COMPLETE -> complete(project, task, input.deliverable());
            case CANCEL -> {
                if (task.status() != NOT_STARTED && task.status() != IN_PROGRESS && task.status() != ON_HOLD) {
                    throw RdChecks.conflict("当前任务状态不允许取消");
                }
                yield CANCELLED;
            }
        };
    }

    private static TaskStatus changeProgress(LockedTask task, TaskStatus current, TaskStatus next) {
        if (task.status() != current) throw RdChecks.conflict("当前任务状态不允许该操作");
        return next;
    }

    private TaskStatus start(ProjectState project, LockedTask task) {
        requireInProgressProject(project);
        if (task.status() != NOT_STARTED || !relations.hasActiveOwner(task.id())) {
            throw RdChecks.conflict("任务须未开始且至少有一名启用责任人");
        }
        return IN_PROGRESS;
    }

    private static TaskStatus complete(ProjectState project, LockedTask task, String deliverable) {
        requireInProgressProject(project);
        if (task.status() != IN_PROGRESS) {
            throw RdChecks.conflict("只有执行中的任务可以完成");
        }
        if (deliverable == null || deliverable.isBlank()) {
            throw RdChecks.field("deliverable", "请填写任务产出");
        }
        return COMPLETED;
    }

    private static void requireInProgressProject(ProjectState project) {
        if (project.status() != RdTypes.ProjectStatus.IN_PROGRESS) {
            throw RdChecks.conflict("只有研发中的项目可以开始或完成任务");
        }
    }

    private LockedTask beforeWrite(CurrentUser actor, long id, Long version) {
        readable(actor, id);
        var task = tasks.state(id, "").orElseThrow(RdChecks::notFound);
        RdChecks.version(version, task.version());
        return task;
    }

    private void readable(CurrentUser actor, long id) {
        access.requireReadable(actor, new ObjectKey(RD_TASK, id));
    }

    private TaskDetail row(CurrentUser actor, long id) {
        return new TaskDetail(loadTask(actor, id), relations.participants(id), relations.attachments(id));
    }

    private Task loadTask(CurrentUser actor, long id) {
        var query = new RdQueries();
        query.projectVisible(access.scope(actor, RD_PROJECT, "p"));
        query.sourceVisible(access.scope(actor, ISSUE, "issue"));
        var task = tasks.find(id, clock.businessDate(), query).orElseThrow(RdChecks::notFound);
        return tasks.enrich(List.of(task), access.scope(actor, RD_TASK, "predecessor")).getFirst();
    }

    private void priority(Long desired, Long current) {
        if (desired != null && !Objects.equals(desired, current)) {
            lookups.requireActiveDictionaryItem(desired, "RD_TASK_PRIORITY", "priorityItemId");
        }
    }

    private void replaceRelations(CurrentUser actor, long project, long task, TaskWrite input) {
        relations.replaceParticipants(project, task, input.participants());
        if (input.attachmentFileIds() != null) {
            files.replace(actor, new ObjectKey(RD_TASK, task),
                    Map.of(UploadPurpose.RD_TASK_ATTACHMENT, input.attachmentFileIds()));
        }
    }

    private static void deadline(String number, TaskStatus status, LocalDate due, LocalDate plannedEnd) {
        if (status != CANCELLED && due != null && (plannedEnd == null || plannedEnd.isAfter(due))) {
            throw RdChecks.deadline(List.of(number));
        }
    }
}
