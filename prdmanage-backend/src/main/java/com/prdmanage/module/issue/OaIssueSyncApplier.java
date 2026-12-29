package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.OaIssueSourceMapper.*;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.issue.IssueMapper.Stored;
import com.prdmanage.module.issue.IssueTypes.Status;
import com.prdmanage.module.issue.OaIssueBatch.Item;
import com.prdmanage.module.issue.OaIssueReferences.Cache;
import com.prdmanage.module.issue.OaIssueReferences.Reservations;
import com.prdmanage.module.sequence.NumberSequenceService;
import com.prdmanage.module.sequence.SequenceKey;
import com.prdmanage.module.system.OperationAudit;
import com.prdmanage.module.system.SecurityAuditEvents;
import com.prdmanage.module.system.SecurityAuditEvents.OaChange;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class OaIssueSyncApplier {
    @org.springframework.beans.factory.annotation.Autowired
    private com.prdmanage.module.performance.review.ReviewOaFactMapper reviewFacts;
    private static final Logger LOG = LoggerFactory.getLogger(OaIssueSyncApplier.class);
    private static final int ATTEMPTS = 3;
    private final IssueService issues;
    private final IssueMapper mapper;
    private final IssueRelations relations;
    private final OaIssueSourceMapper sources;
    private final OaIssueReferences references;
    private final OaIssueMerge merge;
    private final NumberSequenceService numbers;
    private final TransactionTemplate writes;
    private final OperationAudit audit;

    OaIssueSyncApplier(IssueService issues, IssueMapper mapper, IssueRelations relations, OaIssueSourceMapper sources,
                       OaIssueReferences references, OaIssueMerge merge, NumberSequenceService numbers,
                       TransactionTemplate tx, OperationAudit audit) {
        this.issues = issues;
        this.mapper = mapper;
        this.relations = relations;
        this.sources = sources;
        this.references = references;
        this.merge = merge;
        this.numbers = numbers;
        this.audit = audit;
        writes = new TransactionTemplate(tx.getTransactionManager());
        writes.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    Cache newCache() {
        return references.newCache();
    }

    List<Item> group(ArrayNode rows, OaWorkflowClient.Token token) {
        return OaIssueBatch.group(rows, token);
    }

    void apply(long runId, CurrentUser actor, OaSyncSettingsService.Settings settings, Item item,
               OaWorkflowClient.Token token, Cache cache) {
        token.check();
        if (!OaIssueBatch.validDanh(item.danh())) {
            fail(runId, item, "GROUP", "INVALID_DANH", "OA 单号为空或超过 64 个字符", token);
            return;
        }
        try {
            applyWithRetry(new BatchItem(runId, actor, settings, item, token, cache, item.digest(), false));
        } catch (CancellationException e) {
            throw e;
        } catch (RuntimeException e) {
            var failure = failure(e);
            fail(runId, item, "APPLY", failure.code(), failure.reason(), token);
        }
    }

    List<String> laggingDanhs(Set<String> fetchedDanhs) {
        return sources.laggingDanhs().stream().filter(danh -> !fetchedDanhs.contains(danh)).toList();
    }

    void applyLagging(long runId, CurrentUser actor, OaSyncSettingsService.Settings settings, String danh,
                      OaWorkflowClient.Token token, Cache cache) {
        token.check();
        var item = new Item(danh, List.of(), JsonNodeFactory.instance.arrayNode());
        try {
            var raw = sources.laggingRawRows(danh).orElse(null);
            if (raw == null) {
                writes.executeWithoutResult(tx -> {
                    token.check();
                    sources.count(runId, Result.UNCHANGED, false);
                });
                return;
            }
            if (!(raw instanceof ArrayNode rows)) throw new IllegalStateException("OA 来源行格式错误");
            item = new Item(danh, List.of(), rows);
            var grouped = group(rows, token);
            if (grouped.size() != 1 || !danh.equals(grouped.getFirst().danh())) {
                throw new IllegalStateException("OA 来源行与工单号不匹配");
            }
            item = grouped.getFirst();
            applyWithRetry(new BatchItem(runId, actor, settings, item, token, cache, item.digest(), true));
        } catch (CancellationException e) {
            throw e;
        } catch (RuntimeException e) {
            var failure = failure(e);
            fail(runId, item, "REPLAY", failure.code(), failure.reason(), token);
        }
    }

    private void applyWithRetry(BatchItem batch) {
        for (int attempt = 1; ; attempt++) {
            batch.token().check();
            try {
                Seen seen = peek(batch);
                Reserved reserved = reserve(batch, seen);
                writes.executeWithoutResult(tx -> {
                    write(batch, seen, reserved);
                    if (!batch.replay()) {
                        var item = batch.item();
                        long id = seen.source()==null ? sources.find(item.danh(),false).orElseThrow().issueId()
                                : seen.source().issueId();
                        reviewFacts.observe("BSCM04",item.danh(),id,batch.runId(),item.rows());
                    }
                });
                return;
            } catch (RuntimeException error) {
                if (attempt == ATTEMPTS || !retryable(error)) throw error;
                batch.cache().invalidate();
            }
        }
    }

    private Reserved reserve(BatchItem batch, Seen seen) {
        if (skipReplay(batch, seen) || unchanged(batch, seen) || frozen(seen)) {
            return Reserved.EMPTY;
        }
        var archives = merge.reserveArchives(batch.cache(), batch.item(), seen.issue(), seen.source(), batch.token());
        return new Reserved(reserveCustomer(batch, seen), archives);
    }

    private void write(BatchItem batch, Seen seen, Reserved reserved) {
        batch.token().check();
        if (skipReplay(batch, seen)) {
            verify(batch.item(), seen);
            var source = seen.source();
            sources.count(batch.runId(), Result.UNCHANGED, source != null && source.flags().pending());
            return;
        }
        if (unchanged(batch, seen)) {
            repeat(batch, seen);
            return;
        }
        String current = seen.issue() == null ? null : seen.issue().issueNo();
        String number = number(batch.item(), seen.issue(), current);
        boolean numberConflict = !batch.item().danh().equals(number);
        if (frozen(seen)) {
            verify(batch.item(), seen);
            frozen(batch, seen, number, numberConflict);
            return;
        }

        var project = merge.project(batch.actor(), batch.cache(), batch.item(), seen.issue(), seen.source(),
                reserved.archives());
        verify(batch.item(), seen);
        var draft = merge.draft(batch.actor(), batch.item(), seen.issue(), seen.source(), project, number, numberConflict);
        var lifecycle = lifecycle(batch, seen, draft.fallbackProposedOn());
        var change = draft.apply(batch.cache(), currentOwners(seen), reserved.customerNo(), reserved.archives(),
                lifecycle.syncOwners());
        batch.token().check();
        if (seen.issue() == null) create(batch, change, lifecycle);
        else refresh(batch, seen, change, lifecycle);
    }

    private void repeat(BatchItem batch, Seen seen) {
        verify(batch.item(), seen);
        var issue = seen.issue();
        var source = seen.source();
        boolean flagged = flagConflict(batch, seen);
        if (flagged) auditMissingChange(batch, issue.id(), Set.of(OaChange.REVIEW_FLAGS));
        sources.count(batch.runId(), flagged ? Result.UPDATED : Result.UNCHANGED, source.flags().pending() || flagged);
    }

    private boolean flagConflict(BatchItem batch, Seen seen) {
        var issue = seen.issue();
        var source = seen.source();
        if (source.flags().conflict()) return false;
        if (historicallyClosed(seen) && OaIssueLifecycle.invalidArchive(batch.item())) {
            return sources.flagHistoricalArchiveConflict(issue.id());
        }
        var previousNote = source.mapping().closeNote();
        boolean noteConflict = previousNote != null && lifecycle(batch, seen, issue.proposedOn())
                .mergeNote(issue.description(), previousNote).conflict();
        boolean dateConflict = OaIssueMerge.editable(issue) && expectedDateDiffers(batch.item(), issue, source.mapping());
        return (noteConflict || dateConflict) && sources.flagSourceConflict(issue.id(), batch.hash());
    }

    private static boolean expectedDateDiffers(Item item, Stored issue, Mapping mapping) {
        var current = issue.expectedCompletionDate();
        var engineers = item.engineers();
        if (engineers.empty()) return current != null;
        if (engineers.names().isEmpty() || Objects.equals(current, mapping.fields().expectedCompletionDate())) return false;
        var proposed = item.expectedCompletionDate().value();
        return proposed != null && !Objects.equals(current, proposed);
    }

    private List<Long> currentOwners(Seen seen) {
        return seen.issue() == null ? List.of() : relations.oaOwners(seen.issue().id());
    }

    private String number(Item item, Stored issue, String current) {
        if (item.danh().equals(current)) return current;
        Long occupiedBy = mapper.issueIdByNumber(item.danh());
        if (occupiedBy == null || issue != null && occupiedBy == issue.id()) return item.danh();
        if (issue != null) return current;
        if (sources.find(item.danh(), false).isPresent()) throw IssueChecks.versionConflict();
        throw numberConflict();
    }

    private void create(BatchItem batch, OaIssueMerge.Change change, OaIssueLifecycle lifecycle) {
        var item = batch.item();
        var links = change.links();
        var note = lifecycle.mergeNote(null, null);
        var input = new IssueTypes.Create(item.type(), change.title(), batch.settings().priorityItemId(), null, null, null,
                null, links.integrationProjectId(), links.productId(), links.deviceModelId(), links.softwareProductId(),
                change.problem().html(), null, note.description(), null, null);
        long id = issues.createFromOa(batch.actor(), change.identity(), change.customer(), input, change.problem(),
                change.solution(), change.workOrder(), lifecycle, batch.runId());
        saveOwners(id, change.owners());
        var flags = change.flags().withConflict(lifecycle.conflict() || note.conflict());
        var mapping = change.mapping().withCloseNote(note.appliedCloseNote());
        sources.save(true, id, item, batch.hash(), change.applied(), mapping, flags, false);
        sources.count(batch.runId(), Result.CREATED, flags.pending());
    }

    private void refresh(BatchItem batch, Seen seen, OaIssueMerge.Change change, OaIssueLifecycle lifecycle) {
        var issue = seen.issue();
        var note = lifecycle.mergeNote(issue.description(), seen.source().mapping().closeNote());
        boolean businessAudit = change.changed() || lifecycle.changed(issue, note.description());
        if (businessAudit) {
            var edit = new IssueService.OaUpdate(change.identity(), change.title(), change.problem(), change.solution(),
                    change.customer(), change.links(), change.workOrder(), note.description());
            issues.updateFromOa(batch.actor(), issue, edit, lifecycle, batch.runId());
        }
        saveOwners(issue.id(), change.owners());
        var flags = change.flags().withConflict(lifecycle.conflict() || note.conflict());
        var mapping = change.mapping().withCloseNote(note.appliedCloseNote());
        saveSource(batch, seen.source(), change.applied(), mapping, flags, change.owners().changed(), businessAudit);
    }

    private void saveOwners(long issueId, OaIssueMerge.OwnerEdit owners) {
        if (owners.changed()) {
            relations.replaceOaOwners(issueId, owners.before(), owners.after());
        }
    }

    private void frozen(BatchItem batch, Seen seen, String number, boolean numberConflict) {
        var issue = seen.issue();
        var source = seen.source();
        var lifecycle = lifecycle(batch, seen, issue.proposedOn());
        var expected = frozenExpected(batch.item(), issue, source, lifecycle.status());
        var note = lifecycle.mergeNote(issue.description(), source.mapping().closeNote());
        var mapping = expected.mapping().withCloseNote(note.appliedCloseNote());
        var flags = source.flags().withConflict(frozenFieldsDiffer(batch, source) || numberConflict
                || lifecycle.conflict() || expected.conflict() || note.conflict());
        boolean ownersChanged = false;
        if (lifecycle.syncOwners()) {
            var owners = merge.frozenOwners(batch.actor(), batch.cache(), batch.item(), issue, source,
                    currentOwners(seen));
            saveOwners(issue.id(), owners);
            mapping = mapping.withOwners(owners.applied(), owners.confirmed());
            flags = flags.withConflict(owners.conflict());
            ownersChanged = owners.changed();
        }
        batch.token().check();
        boolean businessAudit = !number.equals(issue.issueNo()) || lifecycle.changed(issue, note.description())
                || ownersChanged || !Objects.equals(expected.date(), issue.expectedCompletionDate());
        if (businessAudit) {
            issues.updateFrozenFromOa(batch.actor(), issue, number, expected.date(), lifecycle, note.description(), batch.runId());
        }
        saveSource(batch, source, source.applied(), mapping, flags, ownersChanged, businessAudit);
    }

    private boolean frozenFieldsDiffer(BatchItem batch, Source source) {
        return !source.hash().equals(batch.hash())
                && OaIssueMerge.frozenFieldsDiffer(batch.item(), sources.rawRows(source.issueId()));
    }

    private static FrozenExpected frozenExpected(Item item, Stored issue, Source source, Status target) {
        var current = issue.expectedCompletionDate();
        var mapping = source.mapping();
        boolean protectedDate = mapping.historicalDatesFilled() && issue.status() == Status.CLOSED
                && target == Status.CLOSED && !OaIssueLifecycle.hasCompletionDate(item);
        if (protectedDate || source.mappingVersion() >= EXPECTED_DATE_MAPPING_VERSION && !OaIssueMerge.editable(target)) {
            return new FrozenExpected(current, mapping, false);
        }
        var expected = OaIssueMerge.expectedDate(item, current, mapping.fields().expectedCompletionDate());
        return new FrozenExpected(expected.value(), mapping.withExpectedCompletionDate(expected.applied()), expected.conflict());
    }

    private void saveSource(BatchItem batch, Source before, Applied applied, Mapping mapping, Flags flags,
                            boolean ownersChanged, boolean businessAudit) {
        sources.save(false, before.issueId(), batch.item(), batch.hash(), applied, mapping, flags, batch.replay());
        if (!businessAudit) {
            var changes = EnumSet.noneOf(OaChange.class);
            if (ownersChanged) changes.add(OaChange.OWNERS);
            if (!before.hash().equals(batch.hash()) || !Objects.equals(before.applied(), applied)
                    || !before.mapping().equals(mapping) || !before.currentMapping()) changes.add(OaChange.SOURCE);
            if (!before.flags().equals(flags)) changes.add(OaChange.REVIEW_FLAGS);
            if (!changes.isEmpty()) auditMissingChange(batch, before.issueId(), changes);
        }
        sources.count(batch.runId(), Result.UPDATED, flags.pending());
    }

    private void auditMissingChange(BatchItem batch, long issueId, Set<OaChange> changes) {
        audit.record(batch.actor().id(), "ISSUE", issueId, "OA_UPDATE", SecurityAuditEvents.oaSummary(batch.runId(), changes));
    }

    private static OaIssueLifecycle lifecycle(BatchItem batch, Seen seen, LocalDate fallbackProposedOn) {
        var item = batch.item();
        var issue = seen.issue();
        var source = seen.source();
        boolean historicalDatesFilled = source != null && source.mapping().historicalDatesFilled();
        var result = OaIssueLifecycle.evaluate(item, issue, issue != null && historicallyClosed(seen),
                historicalDatesFilled, fallbackProposedOn);
        boolean upgrading = source != null && source.mappingVersion() < MAPPING_VERSION
                && (batch.replay() || source.hash().equals(batch.hash()));
        if (!upgrading || OaIssueLifecycle.archived(item) || item.date("SHIJWCRQ").value() != null) return result;
        boolean protectedStatus = switch (issue.status()) {
            case CLOSED -> historicallyClosed(seen) || issue.closedBy() != null;
            case RESOLVED -> issue.resolvedBy() != null;
            case UNASSIGNED -> source.mapping().ownersConfirmed();
            case IN_PROGRESS -> false;
        };
        return protectedStatus ? OaIssueLifecycle.preserve(issue, result.conflict()) : result;
    }

    private Seen peek(BatchItem batch) {
        var source = sources.find(batch.item().danh(), false).orElse(null);
        var issue = source == null ? null : mapper.read(source.issueId(), false)
                .orElseThrow(batch.replay() ? IssueChecks::versionConflict : IssueChecks::notFound);
        return new Seen(source, issue);
    }

    private void verify(Item item, Seen seen) {
        Stored locked = seen.issue() == null ? null : mapper.read(seen.issue().id(), true).orElse(null);
        var source = sources.find(item.danh(), true).orElse(null);
        if (!Objects.equals(locked, seen.issue()) || !Objects.equals(source, seen.source())) {
            throw IssueChecks.versionConflict();
        }
    }

    private static boolean unchanged(BatchItem batch, Seen seen) {
        return seen.source() != null && seen.source().currentMapping() && seen.source().hash().equals(batch.hash())
                && batch.item().danh().equals(seen.issue().issueNo());
    }

    private static boolean skipReplay(BatchItem batch, Seen seen) {
        return batch.replay() && (seen.source() == null || seen.source().mappingVersion() >= MAPPING_VERSION);
    }

    private static boolean frozen(Seen seen) {
        return seen.issue() != null && !OaIssueMerge.editable(seen.issue());
    }

    private static boolean historicallyClosed(Seen seen) {
        return seen.issue().status() == Status.CLOSED && seen.source().mapping().historicalClosed();
    }

    private String reserveCustomer(BatchItem batch, Seen seen) {
        if (!OaIssueMerge.canUseCustomer(seen.issue(), seen.source())) return null;
        String original = OaIssueMerge.originalCustomer(batch.item());
        if (original == null || sources.customer(OaIssueBatch.customerName(original)) != null) return null;
        return numbers.next(SequenceKey.CUSTOMER);
    }

    private static boolean retryable(RuntimeException failure) {
        return failure instanceof ConcurrencyFailureException || failure instanceof OaIssueReferences.RetryArchive
                || failure instanceof DuplicateKeyException duplicate && IssueMapper.issueNumberConflict(duplicate)
                || failure instanceof ApiException api && "VERSION_CONFLICT".equals(api.errorCode());
    }

    private static ApiException numberConflict() {
        return new ApiException(HttpStatus.CONFLICT, "OA_ISSUE_NO_CONFLICT", "OA 单号已被其他工单占用");
    }

    private static Failure failure(RuntimeException error) {
        if (error instanceof DuplicateKeyException duplicate && IssueMapper.issueNumberConflict(duplicate)) {
            error = numberConflict();
        }
        if (error instanceof ApiException api) return new Failure(api.errorCode(), api.getMessage());
        String reason = "工单、档案或来源写入失败";
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql) {
                reason += "（数据库错误 " + sql.getErrorCode() + "，SQLState " + sql.getSQLState() + "）";
                break;
            }
        }
        return new Failure("ITEM_WRITE_FAILED", reason);
    }

    private void fail(long runId, Item item, String stage, String code, String reason, OaWorkflowClient.Token token) {
        try {
            writes.executeWithoutResult(tx -> {
                token.check();
                sources.fail(runId, item, stage, code, reason);
            });
            LOG.warn("OA sync {} item failed stage={} errorCode={}", runId, stage, code);
        } catch (CancellationException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalStateException("无法保存失败明细和计数，已停止处理本批", e);
        }
    }

    private record Seen(Source source, Stored issue) {}
    private record FrozenExpected(LocalDate date, Mapping mapping, boolean conflict) {}
    private record BatchItem(long runId, CurrentUser actor, OaSyncSettingsService.Settings settings, Item item,
                             OaWorkflowClient.Token token, Cache cache, String hash, boolean replay) {}
    private record Reserved(String customerNo, Reservations archives) {
        private static final Reserved EMPTY = new Reserved(null, Reservations.EMPTY);
    }
    private record Failure(String code, String reason) {}
}
