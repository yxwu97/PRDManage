package com.prdmanage.module.rd;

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
import com.prdmanage.module.rd.RdTypes.OwnerRef;
import com.prdmanage.module.rd.RdTypes.Role;
import com.prdmanage.module.rd.RdTypes.Task;
import com.prdmanage.module.rd.RdTypes.TaskDetail;
import com.prdmanage.module.rd.RdTypes.TaskStatus;
import com.prdmanage.module.rd.RdTypes.TaskTransition;
import com.prdmanage.module.rd.RdTypes.TaskWrite;
import com.prdmanage.module.sequence.NumberSequenceService;
import com.prdmanage.module.sequence.SequenceKey;
import com.prdmanage.module.system.OperationAudit;
import com.prdmanage.module.system.SystemLookups;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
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

    RdTaskService(RdTaskMapper tasks, RdTaskRelations relations, RdTaskLocks locks, ObjectAccessService access,
                  FileBindingService files, NumberSequenceService sequences, SystemLookups lookups,
                  OperationAudit audit, BusinessClock clock, TransactionTemplate transaction,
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
        var rows = tasks.list(query, RdTaskFilter.order(sort), offset, pageSize, businessDate);
        var ownersByTask = tasks.ownersByTasks(rows.stream().map(Task::id).toList());
        var items = rows.stream().map(row -> row.withOwners(ownersByTask.getOrDefault(row.id(), List.of()))).toList();
        return new PageResult<>(items, tasks.count(query), pageNum, pageSize);
    }

    @Transactional(readOnly = true)
    public TaskDetail detail(CurrentUser actor, long id) {
        readable(actor, id);
        return row(id);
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
        locks.project(projectId).requireUsable();
        var dueDate = locks.packages(projectId, null, links.packageId());
        locks.sources(projectId, null, links.sourceId());
        deadline(number, NOT_STARTED, dueDate, input.plannedEndDate());
        priority(links.priorityId(), null);
        long id = tasks.insert(projectId, number, input, links, clock.utcDateTime());
        replaceRelations(actor, projectId, id, input);
        audit.record(actor.id(), RD_TASK.name(), id, "CREATE");
        return row(id);
    }

    public TaskDetail update(CurrentUser actor, long id, TaskWrite input) {
        LockedTask prior = beforeWrite(actor, id, input.version());
        RdChecks.plannedDates(input.plannedStartDate(), input.plannedEndDate());
        TaskLinks links = TaskLinks.read(input, prior);
        return writes.execute(transaction -> edit(actor, prior, input, links));
    }

    private TaskDetail edit(CurrentUser actor, LockedTask prior, TaskWrite input, TaskLinks links) {
        long projectId = prior.projectId();
        locks.project(projectId).requireUsable();
        var dueDate = locks.packages(projectId, prior.packageId(), links.packageId());
        locks.sources(projectId, prior.sourceIssueId(), links.sourceId());
        LockedTask task = locks.current(prior);
        RdChecks.version(input.version(), task.version());
        deadline(task.taskNo(), task.status(), dueDate, input.plannedEndDate());
        priority(links.priorityId(), task.priorityItemId());
        tasks.update(task.id(), input, links, clock.utcDateTime());
        replaceRelations(actor, projectId, task.id(), input);
        audit.record(actor.id(), RD_TASK.name(), task.id(), "UPDATE");
        return row(task.id());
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
        return row(task.id());
    }

    private TaskStatus nextStatus(ProjectState project, LockedTask task, TaskTransition input) {
        return switch (input.action()) {
            case START -> start(project, task);
            case COMPLETE -> complete(project, task, input.deliverable());
            case CANCEL -> {
                if (task.status() != NOT_STARTED && task.status() != IN_PROGRESS) {
                    throw RdChecks.conflict("当前任务状态不允许取消");
                }
                yield CANCELLED;
            }
        };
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

    private TaskDetail row(long id) {
        var task = tasks.find(id, clock.businessDate()).orElseThrow(RdChecks::notFound);
        var participants = relations.participants(id);
        var owners = participants.stream().filter(person -> person.role() == Role.OWNER)
                .map(person -> new OwnerRef(person.userId(), person.displayName())).toList();
        return new TaskDetail(task.withOwners(owners), participants, relations.attachments(id));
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
