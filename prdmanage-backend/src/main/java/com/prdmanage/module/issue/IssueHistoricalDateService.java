package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.*;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.access.OaSourcePolicy;
import com.prdmanage.module.issue.IssueHistoricalDateMapper.DateRow;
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
class IssueHistoricalDateService {
    private static final String ACTUAL = "实际完成日期";
    private static final String EXPECTED = "预计完成日期";
    private final IssueHistoricalDateMapper dates;
    private final IssueMapper issues;
    private final OperationAudit audit;
    private final BusinessClock clock;

    IssueHistoricalDateService(IssueHistoricalDateMapper dates, IssueMapper issues,
                               OperationAudit audit, BusinessClock clock) {
        this.dates = dates;
        this.issues = issues;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public HistoricalDateCandidatePage candidates(CurrentUser actor, String cutoff, int pageNum, int pageSize) {
        requireAdmin(actor);
        var defaultCutoff = clock.businessDate().minusYears(1);
        var cutoffDate = cutoff == null ? defaultCutoff : cutoffDate(cutoff);
        var items = dates.candidates(cutoffDate, IssueFilter.offset(pageNum, pageSize), pageSize)
                .stream().map(IssueHistoricalDateService::resolveDates).toList();
        return new HistoricalDateCandidatePage(defaultCutoff, cutoffDate,
                new PageResult<>(items, dates.countCandidates(cutoffDate), pageNum, pageSize));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public HistoricalStatusResult execute(CurrentUser actor, HistoricalStatusRequest request) {
        requireAdmin(actor);
        var cutoff = cutoffDate(request.cutoffDate());
        var rows = request.scope() == HistoricalScope.SELECTED
                ? lockSelected(request.items(), cutoff) : dates.lockMatching(cutoff);
        if (rows.isEmpty()) return new HistoricalStatusResult(0, 0);
        var instant = clock.now();
        var today = LocalDate.ofInstant(instant, BusinessClock.BUSINESS_ZONE);
        var now = LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
        var actorName = issues.historicalActorName(actor.id()).replaceAll("\\R", " ");
        var changes = prepare(rows, today, actorName);
        changes.forEach(change -> apply(actor, change, cutoff, now));
        return new HistoricalStatusResult(changes.size(), rows.size() - changes.size());
    }

    private List<DateRow> lockSelected(List<BatchStatusItem> items, LocalDate cutoff) {
        if (items == null || items.isEmpty()) throw IssueChecks.field("items", "请选择要更新的工单");
        var versions = new TreeMap<Long, Long>();
        for (var item : items) {
            if (versions.putIfAbsent(item.id(), item.version()) != null) {
                throw IssueChecks.field("items", "同一工单不能重复提交");
            }
        }
        var rows = dates.lockSelected(versions.keySet());
        if (rows.size() != versions.size()) throw IssueChecks.notFound();
        rows.forEach(row -> OaSourcePolicy.requireManual(row.hasOaSource()));
        rows.forEach(row -> IssueChecks.requireVersion(versions.get(row.id()), row.version()));
        rejectConflicts(rows.stream().filter(row -> row.proposedOn().isAfter(cutoff)).map(DateRow::issueNo).toList(),
                "cutoffDate", "存在申请日期晚于截止日期的工单");
        return rows;
    }

    static HistoricalDateCandidate resolveDates(DateRow row) {
        var fallback = fallback(row);
        var actual = resolve(row.actualCompletionDate(), row.expectedCompletionDate(), EXPECTED, fallback);
        var expected = resolve(row.expectedCompletionDate(), row.actualCompletionDate(), ACTUAL, fallback);
        return new HistoricalDateCandidate(row.id(), row.issueNo(), row.title(), row.status(), row.proposedOn(),
                row.closedOn(), row.requiredCompletionDate(), row.expectedCompletionDate(), row.actualCompletionDate(),
                expected.date(), expected.source(), actual.date(), actual.source(), row.version());
    }

    private static DateChoice resolve(LocalDate original, LocalDate opposite, String oppositeName, DateChoice fallback) {
        if (original != null) return new DateChoice(original, null);
        return opposite == null ? fallback : new DateChoice(opposite, oppositeName);
    }

    private static DateChoice fallback(DateRow row) {
        if (row.requiredCompletionDate() != null) return new DateChoice(row.requiredCompletionDate(), "要求完成日期");
        if (row.closedOn() != null) return new DateChoice(row.closedOn(), "归档日期");
        return new DateChoice(row.proposedOn(), "申请日期");
    }

    private static List<PendingUpdate> prepare(List<DateRow> rows, LocalDate today, String actorName) {
        var changes = new ArrayList<PendingUpdate>();
        var tooLong = new ArrayList<String>();
        for (var row : rows) {
            if (row.status() != Status.CLOSED || row.actualCompletionDate() != null && row.expectedCompletionDate() != null) {
                continue;
            }
            var candidate = resolveDates(row);
            String description = appendDescription(row.description(), candidate, today, actorName);
            if (description.codePointCount(0, description.length()) > 10_000) tooLong.add(row.issueNo());
            else changes.add(new PendingUpdate(candidate, description));
        }
        rejectConflicts(tooLong, "description", "追加历史日期更新说明后超过 10000 字符");
        return changes;
    }

    private static String appendDescription(String prior, HistoricalDateCandidate change, LocalDate today, String actorName) {
        var updates = new ArrayList<String>();
        if (change.actualDateSource() != null) {
            updates.add(dateNote(ACTUAL, change.targetActualCompletionDate(), change.actualDateSource()));
        }
        if (change.expectedDateSource() != null) {
            updates.add(dateNote(EXPECTED, change.targetExpectedCompletionDate(), change.expectedDateSource()));
        }
        String note = "历史日期更新：" + String.join("，", updates) + "，更新日期"
                + today.format(DateTimeFormatter.BASIC_ISO_DATE) + "，更新人：" + actorName;
        return prior == null || prior.isEmpty() ? note : prior + "\n" + note;
    }

    private static String dateNote(String field, LocalDate date, String source) {
        return field + "更新为" + date + "（取自" + source + "）";
    }

    private void apply(CurrentUser actor, PendingUpdate update, LocalDate cutoff, LocalDateTime now) {
        var change = update.candidate();
        dates.update(change, update.description(), now);
        var summary = JsonNodeFactory.instance.objectNode().put("cutoffDate", cutoff.toString())
                .put("actualCompletionDateBefore", Objects.toString(change.actualCompletionDate(), null))
                .put("actualCompletionDateAfter", change.targetActualCompletionDate().toString())
                .put("actualDateSource", change.actualDateSource())
                .put("expectedCompletionDateBefore", Objects.toString(change.expectedCompletionDate(), null))
                .put("expectedCompletionDateAfter", change.targetExpectedCompletionDate().toString())
                .put("expectedDateSource", change.expectedDateSource());
        audit.record(actor.id(), TargetType.ISSUE.name(), change.id(), "HISTORICAL_DATE", summary);
    }

    private static LocalDate cutoffDate(String value) {
        var date = IssueFilter.proposedDate(value, "cutoffDate");
        if (date == null || date.getYear() < 1000) {
            throw IssueChecks.field("cutoffDate", "请选择有效截止日期，年份不得早于 1000");
        }
        return date;
    }

    private static void requireAdmin(CurrentUser actor) {
        if (actor == null || !actor.systemAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "只有系统管理员可更新历史日期");
        }
    }

    private static void rejectConflicts(List<String> conflicts, String field, String message) {
        if (!conflicts.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", message,
                    Map.of("fieldErrors", Map.of(field, message), "conflicts", conflicts), null);
        }
    }

    private record DateChoice(LocalDate date, String source) {}
    private record PendingUpdate(HistoricalDateCandidate candidate, String description) {}
}
