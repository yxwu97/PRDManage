package com.prdmanage.module.presales;

import static com.prdmanage.module.presales.PresalesTypes.*;
import static com.prdmanage.module.presales.PresalesTypes.Status.CLOSED;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.TextNode;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.issue.IssueChecks;
import com.prdmanage.module.presales.PresalesMapper.HistoricalRow;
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
class PresalesHistoricalStatusService {
    private static final String REASON = "强制历史状态更新";
    private static final int DESCRIPTION_LIMIT = 10_000;
    private final PresalesMapper supports;
    private final PresalesRelations relations;
    private final OaPresalesSourceMapper sources;
    private final OperationAudit audit;
    private final BusinessClock clock;

    PresalesHistoricalStatusService(PresalesMapper supports, PresalesRelations relations, OaPresalesSourceMapper sources,
                                   OperationAudit audit, BusinessClock clock) {
        this.supports = supports;
        this.relations = relations;
        this.sources = sources;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public HistoricalCandidatePage candidates(CurrentUser actor, String input, int pageNum, int pageSize) {
        requireAdministrator(actor);
        LocalDate defaultCutoff = clock.businessDate().minusYears(1);
        LocalDate cutoff = input == null ? defaultCutoff : cutoffDate(input);
        long offset = PresalesFilter.offset(pageNum, pageSize);
        var rows = supports.historicalCandidates(cutoff, offset, pageSize);
        int total = supports.countHistoricalCandidates(cutoff);
        return new HistoricalCandidatePage(defaultCutoff, cutoff, new PageResult<>(rows, total, pageNum, pageSize));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public HistoricalStatusResult execute(CurrentUser actor, HistoricalStatusRequest request) {
        requireAdministrator(actor);
        LocalDate cutoff = cutoffDate(request.cutoffDate());
        List<HistoricalRow> rows = request.scope() == HistoricalScope.SELECTED
                ? selected(request.items(), cutoff) : supports.lockHistoricalCandidates(cutoff);
        var stamp = clock.now();
        var moment = new PresalesService.Moment(LocalDate.ofInstant(stamp, BusinessClock.BUSINESS_ZONE),
                LocalDateTime.ofInstant(stamp, ZoneOffset.UTC));
        String actorName = supports.historicalActorName(actor.id());
        var changes = prepareChanges(rows, moment.date(), actorName);
        changes.forEach(change -> close(actor.id(), cutoff, moment, change));
        return new HistoricalStatusResult(changes.size(), rows.size() - changes.size());
    }

    private List<HistoricalRow> selected(List<BatchStatusItem> items, LocalDate cutoff) {
        if (items == null || items.isEmpty()) throw IssueChecks.field("items", "请勾选待更新记录");
        var versions = new TreeMap<Long, Long>();
        for (var item : items) {
            if (versions.putIfAbsent(item.id(), item.version()) != null) {
                throw IssueChecks.field("items", "同一售前支持不能重复提交");
            }
        }
        var rows = new ArrayList<HistoricalRow>();
        var outside = new ArrayList<String>();
        for (var entry : versions.entrySet()) {
            var row = supports.lockHistoricalCandidate(entry.getKey()).orElseThrow(PresalesRules::notFound);
            if (row.version() != entry.getValue()) throw PresalesRules.versionConflict();
            if (row.proposedOn().isAfter(cutoff)) outside.add(row.supportNo());
            rows.add(row);
        }
        if (!outside.isEmpty()) throw conflicts("cutoffDate", "所选记录的提出日期晚于截止日期", outside);
        return rows;
    }

    private static List<Change> prepareChanges(List<HistoricalRow> rows, LocalDate today, String actorName) {
        var changes = new ArrayList<Change>();
        var tooLong = new ArrayList<String>();
        for (var row : rows) {
            if (row.status() == CLOSED) continue;
            String line = REASON + "，源状态：" + statusLabel(row.status()) + "，更新日期"
                    + today.format(DateTimeFormatter.BASIC_ISO_DATE) + "，更新人：" + actorName;
            String prior = row.description();
            String description = prior == null || prior.isEmpty() ? line : prior + "\n" + line;
            if (description.codePointCount(0, description.length()) > DESCRIPTION_LIMIT) {
                tooLong.add(row.supportNo());
            } else {
                changes.add(new Change(row, archiveDate(row), description));
            }
        }
        if (!tooLong.isEmpty()) throw conflicts("description", "追加历史说明后超过 10000 字符", tooLong);
        return changes;
    }

    private void close(long actor, LocalDate cutoff, PresalesService.Moment moment, Change change) {
        var row = change.row();
        supports.updateHistoricalClose(row, change.date(), change.description(), actor, moment.date(), moment.utc());
        relations.log(row.id(), row.status(), CLOSED, TransitionAction.BATCH_STATUS, actor, REASON, moment.utc());
        sources.markHistoricalClosed(row.id());
        var summary = JsonNodeFactory.instance.objectNode().put("cutoffDate", cutoff.toString())
                .put("statusBefore", row.status().name()).put("statusAfter", CLOSED.name())
                .put("actualCompletionDateBefore", Objects.toString(row.actualCompletionDate(), null))
                .put("actualCompletionDateAfter", change.date().toString());
        audit.record(actor, TargetType.PRESALES_SUPPORT.name(), row.id(), "HISTORICAL_STATUS", summary);
    }

    private static LocalDate archiveDate(HistoricalRow row) {
        if (row.actualCompletionDate() != null) return row.actualCompletionDate();
        if (row.expectedCompletionDate() != null) return row.expectedCompletionDate();
        return Objects.requireNonNullElse(row.requiredCompletionDate(), row.proposedOn());
    }

    private static String statusLabel(Status status) {
        return switch (status) {
            case UNASSIGNED -> "未分派";
            case IN_PROGRESS -> "处理中";
            case RESOLVED -> "已解决";
            case CLOSED -> "已关闭";
        };
    }

    private static LocalDate cutoffDate(String input) {
        LocalDate cutoff = PresalesRules.date(TextNode.valueOf(input), null, "cutoffDate");
        if (cutoff == null) throw IssueChecks.field("cutoffDate", "请选择截止日期");
        return cutoff;
    }

    private static void requireAdministrator(CurrentUser actor) {
        if (!actor.systemAdmin()) throw new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "无操作权限");
    }

    private static ApiException conflicts(String field, String message, List<String> records) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", message,
                Map.of("fieldErrors", Map.of(field, message), "conflicts", records), null);
    }

    private record Change(HistoricalRow row, LocalDate date, String description) {}
}
