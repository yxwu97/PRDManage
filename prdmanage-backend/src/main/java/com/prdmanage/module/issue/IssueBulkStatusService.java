package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.*;
import static com.prdmanage.module.issue.IssueTypes.Status.*;
import static com.prdmanage.module.issue.IssueTypes.TransitionAction.BATCH_STATUS;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.access.OaSourcePolicy;
import com.prdmanage.module.issue.IssueMapper.Stored;
import com.prdmanage.module.system.OperationAudit;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class IssueBulkStatusService {
    private final IssueService service;
    private final IssueMapper issues;
    private final IssueRelations relations;
    private final OperationAudit audit;
    private final BusinessClock clock;

    IssueBulkStatusService(IssueService service, IssueMapper issues, IssueRelations relations,
                           OperationAudit audit, BusinessClock clock) {
        this.service = service;
        this.issues = issues;
        this.relations = relations;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BatchStatusResult change(CurrentUser actor, BatchStatusRequest request) {
        return change(actor, request, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BatchStatusResult changeOperations(CurrentUser actor, BatchStatusRequest request) {
        return change(actor, request, true);
    }

    private BatchStatusResult change(CurrentUser actor, BatchStatusRequest request, boolean operationsOnly) {
        var target = Status.valueOf(request.targetStatus());
        var mode = CompletionDateMode.valueOf(request.completionDateMode());
        var explicit = explicitDate(request, mode);
        var versions = versions(request);
        var instant = clock.now();
        var today = LocalDate.ofInstant(instant, BusinessClock.BUSINESS_ZONE);
        var now = LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
        var changes = new ArrayList<PendingChange>();
        var missingDate = new ArrayList<String>();
        // Authorize the entire selection before disclosing that any row has an OA source.
        var locked = new ArrayList<Stored>();
        for (long id : versions.keySet()) {
            var before = issues.read(id, true).orElseThrow(IssueChecks::notFound);
            service.requireReadable(actor, id);
            if (operationsOnly && !before.hasOaSource()) throw IssueChecks.notFound();
            locked.add(before);
        }
        for (var before : locked) {
            OaSourcePolicy.requireManual(before.hasOaSource());
            if (before.status() == CLOSED || (target == RESOLVED && before.status() == RESOLVED)) {
                continue;
            }
            IssueChecks.requireVersion(versions.get(before.id()), before.version());
            var date = switch (mode) {
                case TODAY -> today;
                case REQUIRED -> before.requiredCompletionDate();
                case EXPLICIT -> explicit;
            };
            if (date == null) {
                missingDate.add(before.issueNo());
            } else {
                changes.add(new PendingChange(before,
                        IssueLifecycleEdits.change(before, target, date, false, actor.id(), today, now)));
            }
        }
        if (!missingDate.isEmpty()) {
            String message = "有 " + missingDate.size() + " 条待处理记录缺少要求完成日期";
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", message,
                    Map.of("fieldErrors", Map.of("completionDateMode", message), "conflicts", missingDate), null);
        }
        changes.forEach(change -> apply(actor, change, now));
        return new BatchStatusResult(changes.size(), versions.size() - changes.size());
    }

    private static TreeMap<Long, Long> versions(BatchStatusRequest request) {
        var versions = new TreeMap<Long, Long>();
        for (var item : request.items()) {
            if (versions.putIfAbsent(item.id(), item.version()) != null) {
                throw IssueChecks.field("items", "同一工单不能重复提交");
            }
        }
        return versions;
    }

    private static LocalDate explicitDate(BatchStatusRequest request, CompletionDateMode mode) {
        var value = request.actualCompletionDate();
        String field = "actualCompletionDate";
        if (mode != CompletionDateMode.EXPLICIT) {
            if (IssueChecks.present(value)) throw IssueChecks.field(field, "仅指定日期时可填写实际完成日期");
            return null;
        }
        var date = IssueRules.businessDate(value, null, field, false);
        if (date == null) throw IssueChecks.field(field, "请选择实际完成日期");
        return date;
    }

    private void apply(CurrentUser actor, PendingChange change, LocalDateTime now) {
        var before = change.before();
        var edits = change.edits();
        issues.updateLifecycle(before, edits, now);
        relations.log(before, edits.status(), BATCH_STATUS, actor.id(), now);
        audit.record(actor.id(), TargetType.ISSUE.name(), before.id(), BATCH_STATUS.name(), edits.audit(before));
    }

    private record PendingChange(Stored before, IssueLifecycleEdits edits) {
    }
}
