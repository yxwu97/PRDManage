package com.prdmanage.module.rd;

import static com.prdmanage.module.access.TargetType.RD_PROJECT;
import static com.prdmanage.module.access.TargetType.RD_TASK;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.rd.RdTypes.PackageWrite;
import com.prdmanage.module.rd.RdTypes.TaskPackage;
import com.prdmanage.module.sequence.NumberSequenceService;
import com.prdmanage.module.sequence.SequenceKey;
import com.prdmanage.module.system.OperationAudit;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class RdTaskPackageService {
    private final RdTaskPackageMapper packages;
    private final RdProjectLocks locks;
    private final ObjectAccessService access;
    private final NumberSequenceService sequences;
    private final OperationAudit audit;
    private final BusinessClock clock;
    private final TransactionTemplate createTransaction;
    private final RdCascadeDeleteService cascade;

    RdTaskPackageService(RdTaskPackageMapper packages, RdProjectLocks locks, ObjectAccessService access,
                         NumberSequenceService sequences, OperationAudit audit, BusinessClock clock,
                         TransactionTemplate transaction, RdCascadeDeleteService cascade) {
        this.packages = packages;
        this.locks = locks;
        this.access = access;
        this.sequences = sequences;
        this.audit = audit;
        this.clock = clock;
        this.cascade = cascade;
        this.createTransaction = new TransactionTemplate(transaction.getTransactionManager());
        createTransaction.setIsolationLevel(TransactionTemplate.ISOLATION_READ_COMMITTED);
    }

    @Transactional(readOnly = true)
    public PageResult<TaskPackage> list(CurrentUser actor, long projectId, int pageNum, int pageSize) {
        readable(actor, projectId);
        return list(actor, packageFilters(null, projectId), pageNum, pageSize);
    }

    @Transactional(readOnly = true)
    public PageResult<TaskPackage> listAll(CurrentUser actor, String q, Long projectId, int pageNum, int pageSize) {
        var filters = packageFilters(q, projectId);
        filters.scope(access.scope(actor, RD_PROJECT, "proj"));
        return list(actor, filters, pageNum, pageSize);
    }

    private PageResult<TaskPackage> list(CurrentUser actor, RdQueries filters, int pageNum, int pageSize) {
        long offset = RdQueries.offset(pageNum, pageSize);
        var rows = packages.list(filters, offset, pageSize, access.scope(actor, RD_TASK, "t"));
        return new PageResult<>(rows, packages.count(filters), pageNum, pageSize);
    }

    private static RdQueries packageFilters(String q, Long projectId) {
        var filters = new RdQueries();
        if (projectId != null) filters.where("pack.project_id=:project", "project", projectId);
        if (q != null && !q.isBlank()) {
            filters.where("(pack.name LIKE :q ESCAPE '!' OR pack.package_no LIKE :q ESCAPE '!')", "q", RdQueries.like(q));
        }
        return filters;
    }

    @Transactional(readOnly = true)
    public TaskPackage detail(CurrentUser actor, long projectId, long id) {
        readable(actor, projectId);
        return row(actor, projectId, id);
    }

    public TaskPackage create(CurrentUser actor, long projectId, PackageWrite input) {
        readable(actor, projectId);
        RdChecks.text(input.sourceDescription(), "sourceDescription");
        RdChecks.text(input.description(), "description");
        String number = sequences.next(SequenceKey.RD_TASK_PACKAGE);
        return createTransaction.execute(transaction -> {
            writable(actor, projectId);
            long id = packages.insert(projectId, number, actor.id(), clock.businessDate(), input, clock.utcDateTime());
            audit.record(actor.id(), "RD_TASK_PACKAGE", id, "CREATE");
            return row(actor, projectId, id);
        });
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TaskPackage update(CurrentUser actor, long projectId, long id, PackageWrite input) {
        writable(actor, projectId);
        var pack = packages.lock(projectId, id, true).orElseThrow(RdChecks::notFound);
        RdChecks.version(input.version(), pack.version());
        if (input.dueDate() != null && !input.dueDate().equals(pack.dueDate())) {
            var conflicts = packages.deadlineConflicts(projectId, id, input.dueDate());
            if (!conflicts.isEmpty()) {
                throw RdChecks.deadline(conflicts);
            }
        }
        packages.update(projectId, id, input, clock.utcDateTime());
        audit.record(actor.id(), "RD_TASK_PACKAGE", id, "UPDATE");
        return row(actor, projectId, id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(CurrentUser actor, long projectId, long id, long version) {
        readable(actor, projectId);
        locks.lockProject(projectId, false).requireUnarchived();
        readable(actor, projectId);
        var pack = packages.lock(projectId, id, true).orElseThrow(RdChecks::notFound);
        RdChecks.version(version, pack.version());
        int count = cascade.deletePackageTasks(projectId, id);
        packages.delete(projectId, id, version);
        audit.record(actor.id(), "RD_TASK_PACKAGE", id, "DELETE",
                JsonNodeFactory.instance.objectNode().put("taskCount", count));
    }

    private void writable(CurrentUser actor, long projectId) {
        var state = locks.acquire(Set.of(projectId), Set.of(), false).get(projectId);
        readable(actor, projectId);
        state.requireUsable();
    }

    private void readable(CurrentUser actor, long projectId) {
        access.requireReadable(actor, new ObjectKey(RD_PROJECT, projectId));
    }

    private TaskPackage row(CurrentUser actor, long projectId, long id) {
        return packages.find(projectId, id, access.scope(actor, RD_TASK, "t")).orElseThrow(RdChecks::notFound);
    }
}
