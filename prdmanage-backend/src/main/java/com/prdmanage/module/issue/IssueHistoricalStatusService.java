package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.*;
import static com.prdmanage.module.issue.IssueTypes.Status.CLOSED;
import static com.prdmanage.module.issue.IssueTypes.TransitionAction.BATCH_STATUS;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.issue.IssueMapper.HistoricalRow;
import com.prdmanage.module.system.OperationAudit;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class IssueHistoricalStatusService {
    private final IssueMapper issues;
    private final IssueRelations relations;
    private final OaIssueSourceMapper oaSources;
    private final OperationAudit audit;
    private final BusinessClock clock;

    IssueHistoricalStatusService(IssueMapper issues, IssueRelations relations, OaIssueSourceMapper oaSources,
                                 OperationAudit audit, BusinessClock clock) {
        this.issues = issues;
        this.relations = relations;
        this.oaSources = oaSources;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public HistoricalCandidatePage candidates(CurrentUser actor, String cutoff, int pageNum, int pageSize) {
        requireAdmin(actor);
        var defaultCutoff = clock.businessDate().minusYears(1);
        var cutoffDate = cutoff == null ? defaultCutoff : cutoffDate(cutoff);
        long offset = IssueFilter.offset(pageNum, pageSize);
        var candidates = issues.historicalCandidates(cutoffDate, offset, pageSize);
        int total = issues.countHistoricalCandidates(cutoffDate);
        return new HistoricalCandidatePage(defaultCutoff, cutoffDate,
                new PageResult<>(candidates, total, pageNum, pageSize));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public HistoricalStatusResult execute(CurrentUser actor, HistoricalStatusRequest request) {
        requireAdmin(actor);
        var cutoff = cutoffDate(request.cutoffDate());
        var rows = request.scope() == HistoricalScope.SELECTED
                ? lockSelected(request.items(), cutoff) : issues.lockHistorical(cutoff);
        var instant = clock.now();
        var today = LocalDate.ofInstant(instant, BusinessClock.BUSINESS_ZONE);
        var now = LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
        var changes = prepare(rows, today, issues.historicalActorName(actor.id()));
        changes.forEach(change -> apply(actor, change, cutoff, today, now));
        return new HistoricalStatusResult(changes.size(), rows.size() - changes.size());
    }

    private List<HistoricalRow> lockSelected(List<BatchStatusItem> items, LocalDate cutoff) {
        if (items == null || items.isEmpty()) throw IssueChecks.field("items", "请选择要更新的工单");
        var versions = new TreeMap<Long, Long>();
        for (var item : items) {
            if (versions.putIfAbsent(item.id(), item.version()) != null) {
                throw IssueChecks.field("items", "同一工单不能重复提交");
            }
        }
        var rows = issues.lockHistorical(versions.keySet());
        if (rows.size() != versions.size()) throw IssueChecks.notFound();
        rows.forEach(row -> IssueChecks.requireVersion(versions.get(row.id()), row.version()));
        var outsideCutoff = rows.stream().filter(row -> row.proposedOn().isAfter(cutoff))
                .map(HistoricalRow::issueNo).toList();
        rejectConflicts(outsideCutoff, "cutoffDate", "存在申请日期晚于截止日期的工单");
        return rows;
    }

    private static List<PendingClose> prepare(List<HistoricalRow> rows, LocalDate today, String actorName) {
        var changes = new ArrayList<PendingClose>();
        var tooLong = new ArrayList<String>();
        for (var row : rows) {
            if (row.status() == CLOSED) continue;
            String description = appendDescription(row.description(), row.status(), today, actorName);
            if (description.codePointCount(0, description.length()) > 10_000) {
                tooLong.add(row.issueNo());
            } else {
                changes.add(new PendingClose(row, description));
            }
        }
        rejectConflicts(tooLong, "description", "追加历史状态更新说明后超过 10000 字符");
        return changes;
    }

    private void apply(CurrentUser actor, PendingClose change, LocalDate cutoff, LocalDate today, LocalDateTime now) {
        var before = change.before();
        issues.updateHistoricalClose(before, change.description(), actor.id(), today, now);
        oaSources.markHistoricalClosed(before.id());
        relations.log(before.id(), before.status(), CLOSED, BATCH_STATUS, actor.id(), now);
        var summary = JsonNodeFactory.instance.objectNode()
                .put("cutoffDate", cutoff.toString())
                .put("statusBefore", before.status().name()).put("statusAfter", CLOSED.name())
                .put("actualCompletionDateBefore", Objects.toString(before.actualCompletionDate(), null))
                .put("actualCompletionDateAfter", before.targetActualCompletionDate().toString());
        audit.record(actor.id(), TargetType.ISSUE.name(), before.id(), "HISTORICAL_STATUS", summary);
    }

    private static LocalDate cutoffDate(String value) {
        var date = IssueFilter.proposedDate(value, "cutoffDate");
        if (date == null || date.getYear() < 1000) {
            throw IssueChecks.field("cutoffDate", "请选择有效截止日期，年份不得早于 1000");
        }
        return date;
    }

    private static String appendDescription(String prior, Status status, LocalDate today, String actorName) {
        String label = switch (status) {
            case UNASSIGNED -> "未分派";
            case IN_PROGRESS -> "处理中";
            case RESOLVED -> "已解决";
            case CLOSED -> "已关闭";
        };
        String note = "强制历史状态更新，源状态：" + label + "，更新日期"
                + today.format(DateTimeFormatter.BASIC_ISO_DATE) + "，更新人：" + actorName;
        return prior == null || prior.isEmpty() ? note : prior + "\n" + note;
    }

    private static void requireAdmin(CurrentUser actor) {
        if (actor == null || !actor.systemAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "只有系统管理员可更新历史状态");
        }
    }

    private static void rejectConflicts(List<String> conflicts, String field, String message) {
        if (!conflicts.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", message,
                    Map.of("fieldErrors", Map.of(field, message), "conflicts", conflicts), null);
        }
    }

    private record PendingClose(HistoricalRow before, String description) {
    }
}
