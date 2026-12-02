package com.prdmanage.module.rd.imp;

import static com.prdmanage.module.rd.imp.RdImportTypes.*;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.file.DocumentImportFiles.Content;
import com.prdmanage.module.rd.RdProjectLocks;
import com.prdmanage.module.rd.RdProjectLocks.ProjectState;
import com.prdmanage.module.rd.RdTypes.ProjectStatus;
import com.prdmanage.module.rd.RdTypes.Role;
import com.prdmanage.module.sequence.NumberSequenceService;
import com.prdmanage.module.sequence.SequenceKey;
import com.prdmanage.module.system.OperationAudit;
import com.prdmanage.module.system.UserService;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class RdProjectImportRowApplier {
    private final RdProjectLocks locks;
    private final RdImportDataMapper data;
    private final RdProjectImportMapper runs;
    private final RdProjectImportAttachmentService attachments;
    private final UserService users;
    private final NumberSequenceService sequences;
    private final TransactionTemplate withoutTransaction;
    private final BusinessClock clock;
    private final OperationAudit audit;

    RdProjectImportRowApplier(RdProjectLocks locks, RdImportDataMapper data, RdProjectImportMapper runs,
                              RdProjectImportAttachmentService attachments, UserService users,
                              NumberSequenceService sequences, BusinessClock clock, OperationAudit audit,
                              PlatformTransactionManager manager) {
        this.locks = locks;
        this.data = data;
        this.runs = runs;
        this.attachments = attachments;
        this.users = users;
        this.sequences = sequences;
        this.withoutTransaction = new TransactionTemplate(manager);
        withoutTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_NOT_SUPPORTED);
        this.clock = clock;
        this.audit = audit;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public long project(long runId, CurrentUser actor, SheetName sheet) {
        locks.lockProjectTreeForImport();
        var matches = data.projects(sheet.project());
        if (matches.size() > 1) throw invalid("AMBIGUOUS_PROJECT_NAME", "有多个同名研发项目，请先确定唯一项目");
        if (!matches.isEmpty()) return writable(matches.getFirst()).id();

        Long manager = sheet.manager().isEmpty() ? null : person(actor, sheet.manager());
        String number = sequences.nextYearlyRdProject(clock.businessDate().getYear());
        long project = data.insertProject(sheet, number, manager, clock.utcDateTime());
        if (manager != null) data.member(project, manager, clock.utcDateTime());
        audit.record(actor.id(), TargetType.RD_PROJECT.name(), project, "IMPORT_CREATE");
        runs.projectCreated(runId);
        return project;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void apply(long runId, CurrentUser actor, long projectId, String sheet, RowSpec row,
                      Map<String, Content> originals) {
        var project = writable(projectId);
        if (row.work().codePointCount(0, row.work().length()) > 120) {
            throw invalid("WORK_NAME_TOO_LONG", "工作内容不能超过 120 字符");
        }
        var status = taskStatus(row.status());
        var planned = row.planned().require("预计完成时间");
        var actual = row.actual().require("实际完成时间");
        var result = row.kind() == Kind.PACKAGE
                ? taskPackage(actor, project, sheet, row, planned, originals)
                : task(actor, projectId, sheet, row, status, planned, actual, originals);
        runs.rowApplied(runId, result);
    }

    private Applied taskPackage(CurrentUser actor, ProjectState project, String sheet, RowSpec row, LocalDate due,
                                Map<String, Content> originals) {
        Long existing = data.findPackage(project.id(), row.work());
        if (existing == null) {
            var owners = people(row.owners());
            long issuer = !owners.isEmpty() ? person(actor, owners.getFirst())
                    : project.managerId() == null ? actor.id() : project.managerId();
            String number = nextNumber(SequenceKey.RD_TASK_PACKAGE);
            long id = data.insertPackage(project.id(), row, number, issuer, clock.businessDate(), due, clock.utcDateTime());
            audit.record(actor.id(), "RD_TASK_PACKAGE", id, "IMPORT_CREATE");
        }
        int docs = attachments.apply(actor, new ObjectKey(TargetType.RD_PROJECT, project.id()), sheet, row, originals);
        return new Applied(existing == null ? 1 : 0, 0, 0, docs);
    }

    private Applied task(CurrentUser actor, long project, String sheet, RowSpec row,
                         com.prdmanage.module.rd.RdTypes.TaskStatus status, LocalDate planned, LocalDate actual,
                         Map<String, Content> originals) {
        Long taskPackage = row.parent().isEmpty() ? null : data.findPackage(project, row.parent());
        String description = row.remarks();
        if (taskPackage == null && !row.parent().isEmpty()) {
            description += (description.isEmpty() ? "" : "\n") + "【父记录-未检索到：" + row.parent() + "】";
        }
        var fields = new RdImportDataMapper.TaskDates(status, planned, actual, description);
        Long existing = data.findTask(project, taskPackage, row.work());
        long id;
        if (existing == null) {
            id = data.insertTask(project, taskPackage, nextNumber(SequenceKey.RD_TASK), row.work(),
                    fields, clock.utcDateTime());
        } else {
            id = existing;
            data.updateTask(id, fields, clock.utcDateTime());
        }
        data.removeTaskPeople(id);
        setPeople(actor, project, id, Role.OWNER, row.owners());
        setPeople(actor, project, id, Role.ASSISTANT, row.assistants());
        setPeople(actor, project, id, Role.REVIEWER, row.reviewers());
        int docs = attachments.apply(actor, new ObjectKey(TargetType.RD_TASK, id), sheet, row, originals);
        audit.record(actor.id(), TargetType.RD_TASK.name(), id, existing == null ? "IMPORT_CREATE" : "IMPORT_UPDATE");
        return new Applied(0, existing == null ? 1 : 0, existing == null ? 0 : 1, docs);
    }

    private String nextNumber(SequenceKey key) {
        return withoutTransaction.execute(ignored -> sequences.next(key));
    }

    private void setPeople(CurrentUser actor, long project, long task, Role role, String raw) {
        var ids = new LinkedHashSet<Long>();
        for (String name : people(raw)) ids.add(person(actor, name));
        var now = clock.utcDateTime();
        for (long id : ids) {
            data.member(project, id, now);
            data.taskPerson(task, role, id, now);
        }
    }

    private long person(CurrentUser actor, String name) {
        var normalized = Normalizer.normalize(name, Normalizer.Form.NFKC).strip();
        if (normalized.codePointCount(0, normalized.length()) > 120) {
            throw invalid("PERSON_NAME_TOO_LONG", "人员姓名不能超过 120 字符");
        }
        Long id = data.person(normalized);
        return id != null ? id : users.createFromImport(actor, normalized, data.rootDepartment());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void recalculate(long projectId, long runId) {
        writable(projectId);
        data.recalculateDates(projectId, clock.utcDateTime());
        runs.sheetFinished(runId);
    }

    private ProjectState writable(long id) {
        var state = locks.lockProject(id, false);
        try {
            state.requireUsable();
        } catch (ApiException failure) {
            if (state.status() == ProjectStatus.CLOSED && !state.archived()) {
                throw new ApiException(failure.status(), "PROJECT_READ_ONLY", failure.getMessage());
            }
            throw failure;
        }
        return state;
    }
}
