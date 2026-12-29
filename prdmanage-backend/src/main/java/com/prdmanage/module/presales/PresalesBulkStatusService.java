package com.prdmanage.module.presales;

import static com.prdmanage.module.presales.PresalesTypes.*;
import static com.prdmanage.module.presales.PresalesTypes.Status.*;
import static com.prdmanage.module.presales.PresalesTypes.TransitionAction.BATCH_STATUS;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.issue.IssueChecks;
import com.prdmanage.module.presales.PresalesMapper.Stored;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class PresalesBulkStatusService {
    private final PresalesService service;
    private final PresalesMapper supports;

    PresalesBulkStatusService(PresalesService service, PresalesMapper supports) {
        this.service = service;
        this.supports = supports;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BatchStatusResult change(CurrentUser actor, BatchStatusRequest request, Workflow workflow) {
        var target = Status.valueOf(request.targetStatus());
        var mode = CompletionDateMode.valueOf(request.completionDateMode());
        var explicit = explicitDate(request, mode);
        var versions = versions(request);
        var moment = service.now();
        var changes = new ArrayList<Change>();
        var missing = new ArrayList<String>();
        for (var entry : versions.entrySet()) {
            service.requireReadable(actor, entry.getKey());
            supports.requireWorkflow(entry.getKey(), workflow);
            var before = supports.read(entry.getKey(), true).orElseThrow(PresalesRules::notFound);
            service.requireReadable(actor, before.id());
            supports.requireManual(before.id());
            if (before.version() != entry.getValue()) throw PresalesRules.versionConflict();
            if (before.status() == CLOSED || before.status() == target) continue;
            var date = switch (mode) {
                case TODAY -> moment.date();
                case REQUIRED -> before.requiredCompletionDate();
                case EXPLICIT -> explicit;
            };
            if (date == null) {
                missing.add(before.supportNo());
            } else {
                var edits = PresalesLifecycleEdits.change(before, target, date, false, actor.id(), moment.date(), moment.utc());
                changes.add(new Change(before, edits));
            }
        }
        if (!missing.isEmpty()) {
            String message = "有 " + missing.size() + " 条待处理记录缺少要求完成日期";
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", message,
                    Map.of("fieldErrors", Map.of("completionDateMode", message), "conflicts", missing), null);
        }
        for (var change : changes) {
            supports.updateLifecycle(change.before(), change.edits(), moment.utc());
            service.recordManual(actor, change.before(), change.edits(), BATCH_STATUS, null, moment.utc(), false);
        }
        return new BatchStatusResult(changes.size(), versions.size() - changes.size());
    }

    private static TreeMap<Long, Long> versions(BatchStatusRequest request) {
        var result = new TreeMap<Long, Long>();
        for (var item : request.items()) {
            if (result.putIfAbsent(item.id(), item.version()) != null) {
                throw IssueChecks.field("items", "同一售前支持不能重复提交");
            }
        }
        return result;
    }

    private static LocalDate explicitDate(BatchStatusRequest request, CompletionDateMode mode) {
        var input = request.actualCompletionDate();
        String field = "actualCompletionDate";
        if (mode != CompletionDateMode.EXPLICIT) {
            if (IssueChecks.present(input)) throw IssueChecks.field(field, "仅指定日期时可填写实际完成日期");
            return null;
        }
        var result = PresalesRules.date(input, null, field);
        if (result == null) throw IssueChecks.field(field, "请选择实际完成日期");
        return result;
    }

    private record Change(Stored before, PresalesLifecycleEdits edits) {}
}
