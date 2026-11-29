package com.prdmanage.module.rd;

import static com.prdmanage.module.access.TargetType.RD_PROJECT;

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

    RdTaskPackageService(RdTaskPackageMapper packages, RdProjectLocks locks, ObjectAccessService access,
                         NumberSequenceService sequences, OperationAudit audit, BusinessClock clock,
                         TransactionTemplate transaction) {
        this.packages = packages;
        this.locks = locks;
        this.access = access;
        this.sequences = sequences;
        this.audit = audit;
        this.clock = clock;
        this.createTransaction = new TransactionTemplate(transaction.getTransactionManager());
        createTransaction.setIsolationLevel(TransactionTemplate.ISOLATION_READ_COMMITTED);
    }

    @Transactional(readOnly = true)
    public PageResult<TaskPackage> list(CurrentUser actor, long projectId, int pageNum, int pageSize) {
        readable(actor, projectId);
        long offset = RdQueries.offset(pageNum, pageSize);
        return new PageResult<>(packages.list(projectId, offset, pageSize), packages.count(projectId), pageNum, pageSize);
    }

    @Transactional(readOnly = true)
    public TaskPackage detail(CurrentUser actor, long projectId, long id) {
        readable(actor, projectId);
        return row(projectId, id);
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
            return row(projectId, id);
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
        return row(projectId, id);
    }

    private void writable(CurrentUser actor, long projectId) {
        var state = locks.acquire(Set.of(projectId), Set.of(), false).get(projectId);
        readable(actor, projectId);
        state.requireUsable();
    }

    private void readable(CurrentUser actor, long projectId) {
        access.requireReadable(actor, new ObjectKey(RD_PROJECT, projectId));
    }

    private TaskPackage row(long projectId, long id) {
        return packages.find(projectId, id).orElseThrow(RdChecks::notFound);
    }
}
