package com.prdmanage.module.integration;

import static com.prdmanage.module.integration.IntegrationTypes.*;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.file.FileBindingService;
import com.prdmanage.module.file.UploadPurpose;
import com.prdmanage.module.integration.IntegrationTaskMapper.TaskState;
import com.prdmanage.module.system.OperationAudit;
import com.prdmanage.module.system.SystemLookups;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class IntegrationTaskService {
    private final IntegrationTaskMapper tasks;
    private final IntegrationProjectService projects;
    private final ObjectAccessService access;
    private final FileBindingService files;
    private final SystemLookups lookups;
    private final OperationAudit audit;
    private final BusinessClock clock;

    IntegrationTaskService(IntegrationTaskMapper tasks, IntegrationProjectService projects, ObjectAccessService access,
                           FileBindingService files, SystemLookups lookups, OperationAudit audit, BusinessClock clock) {
        this.tasks = tasks;
        this.projects = projects;
        this.access = access;
        this.files = files;
        this.lookups = lookups;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResult<Task> list(CurrentUser actor, TaskFilter filter, String sort, int page, int size, boolean activeOnly) {
        if (filter.projectId() != null) {
            access.requireReadable(actor, new ObjectKey(TargetType.INTEGRATION_PROJECT, filter.projectId()));
        }
        var query = tasks.selection(actor, access, filter, activeOnly);
        var rows = tasks.list(query, access, actor, sort, IntegrationChecks.offset(page, size), size, clock.businessDate());
        return new PageResult<>(rows, tasks.count(query), page, size);
    }

    @Transactional(readOnly = true)
    public TaskDetail detail(CurrentUser actor, long id) {
        access.requireReadable(actor, key(id));
        return find(actor, id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TaskDetail create(CurrentUser actor, long project, TaskWrite data) {
        projects.shareWritable(actor, project);
        validate(data, null);
        long id = tasks.create(project, number(data), data, clock.utcDateTime());
        files(actor, id, data.attachmentFileIds());
        audit(actor, id, "CREATE");
        return find(actor, id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TaskDetail update(CurrentUser actor, long project, long task, TaskWrite data) {
        projects.shareWritable(actor, project);
        access.requireReadable(actor, key(task));
        var current = lock(project, task, data.version());
        if (!current.taskNo().equals(number(data))) {
            throw IntegrationChecks.field("taskNo", "交付任务编号创建后保持不变");
        }
        validate(data, current.ownerId());
        tasks.update(current, data, clock.utcDateTime());
        files(actor, task, data.attachmentFileIds());
        audit(actor, task, "UPDATE");
        return find(actor, task);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TaskDetail transition(CurrentUser actor, long id, TaskTransition data) {
        access.requireReadable(actor, key(id));
        var reference = tasks.state(id, "").orElseThrow(IntegrationChecks::missing);
        var project = projects.shareWritable(actor, reference.projectId());
        var task = lock(project.id(), id, data.version());
        var status = next(project.status(), task, data.action());
        if (status == TaskStatus.COMPLETED && IntegrationChecks.optional(data.deliverable()) == null) {
            throw IntegrationChecks.field("deliverable", "请填写交付结果");
        }
        var today = clock.businessDate();
        var start = status == TaskStatus.IN_PROGRESS ? today : task.actualStartDate();
        var end = status == TaskStatus.COMPLETED ? today : task.actualEndDate();
        tasks.transition(task, status, start, end, IntegrationChecks.optional(data.deliverable()), clock.utcDateTime());
        audit(actor, id, data.action().name());
        return find(actor, id);
    }

    private TaskStatus next(ProjectStatus project, TaskState task, TaskAction action) {
        return switch (action) {
            case START -> {
                if (project != ProjectStatus.IN_PROGRESS || task.status() != TaskStatus.NOT_STARTED
                        || task.ownerId() == null || lookups.activeUser(task.ownerId()).isEmpty()) {
                    throw IntegrationChecks.invalidAction();
                }
                yield TaskStatus.IN_PROGRESS;
            }
            case COMPLETE -> {
                if (project != ProjectStatus.IN_PROGRESS || task.status() != TaskStatus.IN_PROGRESS) {
                    throw IntegrationChecks.invalidAction();
                }
                yield TaskStatus.COMPLETED;
            }
            case CANCEL -> {
                if (task.status() != TaskStatus.NOT_STARTED && task.status() != TaskStatus.IN_PROGRESS) {
                    throw IntegrationChecks.invalidAction();
                }
                yield TaskStatus.CANCELLED;
            }
        };
    }

    private void validate(TaskWrite data, Long existingOwner) {
        WarrantyDates.databaseDate(data.plannedStartDate(), "plannedStartDate");
        WarrantyDates.databaseDate(data.plannedEndDate(), "plannedEndDate");
        IntegrationChecks.dates(data.plannedStartDate(), data.plannedEndDate());
        if (data.ownerId() != null && !Objects.equals(data.ownerId(), existingOwner)) {
            lookups.requireActiveUser(data.ownerId(), "ownerId");
        }
    }

    private TaskState lock(long project, long id, Long version) {
        var task = tasks.lock(project, id).orElseThrow(IntegrationChecks::missing);
        IntegrationChecks.version(task.version(), version);
        return task;
    }

    private TaskDetail find(CurrentUser actor, long id) {
        var row = tasks.find(id, clock.businessDate(), access, actor).orElseThrow(IntegrationChecks::missing);
        return new TaskDetail(row, tasks.attachments(id));
    }

    private void files(CurrentUser actor, long id, List<Long> attachments) {
        if (attachments != null) files.replace(actor, key(id), Map.of(UploadPurpose.INTEGRATION_TASK_ATTACHMENT, attachments));
    }

    private static ObjectKey key(long id) {
        return new ObjectKey(TargetType.INTEGRATION_TASK, id);
    }

    private static String number(TaskWrite data) {
        return IntegrationChecks.number(data.taskNo(), "taskNo");
    }

    private void audit(CurrentUser actor, long id, String action) {
        audit.record(actor.id(), TargetType.INTEGRATION_TASK.name(), id, action);
    }
}
