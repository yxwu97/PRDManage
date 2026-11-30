package com.prdmanage.module.presales;

import static com.prdmanage.module.issue.OaSyncRunMapper.Result.*;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.issue.OaIssueReferences;
import com.prdmanage.module.issue.OaIssueReferences.Cache;
import com.prdmanage.module.issue.OaSyncRunMapper;
import com.prdmanage.module.issue.OaWorkflowClient.Token;
import com.prdmanage.module.presales.OaPresalesBatch.Item;
import com.prdmanage.module.presales.OaPresalesSourceMapper.Source;
import com.prdmanage.module.presales.PresalesMapper.Stored;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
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
class OaPresalesSyncApplier {
    private static final Logger LOG = LoggerFactory.getLogger(OaPresalesSyncApplier.class);
    private static final int ATTEMPTS = 3;
    private final PresalesMapper supports;
    private final PresalesRelations relations;
    private final PresalesService service;
    private final OaPresalesSourceMapper sources;
    private final OaIssueReferences references;
    private final OaPresalesMerge merge;
    private final TransactionTemplate writes;

    OaPresalesSyncApplier(PresalesMapper supports, PresalesRelations relations, PresalesService service,
                          OaPresalesSourceMapper sources, OaIssueReferences references,
                          OaPresalesMerge merge, TransactionTemplate transaction) {
        this.supports = supports;
        this.relations = relations;
        this.service = service;
        this.sources = sources;
        this.references = references;
        this.merge = merge;
        writes = new TransactionTemplate(transaction.getTransactionManager());
        writes.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    Cache newCache() {
        return references.newCache();
    }

    void apply(OaSyncRunMapper runs, long run, CurrentUser actor, Item item, Token token, Cache cache) {
        token.check();
        var input = new Input(runs, run, actor, item, token, cache, item.digest());
        if (!OaPresalesBatch.validDanh(item.danh())) {
            fail(input, "GROUP", "INVALID_DANH", "OA 单号为空或超过 64 个字符");
            return;
        }
        try {
            retry(input);
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (RuntimeException failure) {
            var error = describe(failure);
            fail(input, "APPLY", error.code(), error.reason());
        }
    }

    private void retry(Input input) {
        for (int attempt = 1; ; attempt++) {
            input.token().check();
            try {
                var seen = peek(input.item().danh());
                var reserved = unchanged(input, seen) || seen.historicalClosure() ? null : merge.reserve(input.cache(), input.item(),
                        seen.support(), seen.source(), input.token());
                writes.executeWithoutResult(tx -> write(input, seen, reserved));
                return;
            } catch (RuntimeException failure) {
                if (attempt >= ATTEMPTS || !retryable(failure)) throw failure;
                input.cache().invalidate();
            }
        }
    }

    private Seen peek(String danh) {
        var source = sources.find(danh, false).orElse(null);
        var support = source == null ? null : supports.read(source.supportId(), false).orElseThrow(PresalesRules::notFound);
        return new Seen(source, support);
    }

    private void write(Input input, Seen seen, OaPresalesMerge.Prepared prepared) {
        input.token().check();
        if (unchanged(input, seen)) {
            verify(input.item(), seen);
            countUnchanged(input, seen);
            return;
        }
        boolean frozen = seen.historicalClosure();
        var project = frozen ? null : merge.project(input.actor(), input.cache(), input.item(), seen.support(), seen.source(), prepared);
        verify(input.item(), seen);
        String number = number(input.item(), seen.support());
        var currentOwners = seen.support() == null ? List.<Long>of() : relations.owners(seen.support().id());
        var change = frozen ? merge.frozen(input.item(), seen.support(), seen.source(), currentOwners, number)
                : merge.merge(input.actor(), input.cache(), input.item(), seen.support(), seen.source(),
                        project, currentOwners, prepared, number);
        input.token().check();
        boolean insert = seen.support() == null;
        long id = insert ? service.createFromOa(input.actor(), change.write(), input.run()) : seen.support().id();
        if (frozen) service.updateFrozenFromOa(input.actor(), seen.support(), change.write(), input.run());
        else if (!insert) service.updateFromOa(input.actor(), seen.support(), change.write(), input.run());
        sources.save(insert, id, input.item(), input.hash(), change.applied(), change.mapping(),
                change.pendingCustomer(), change.pendingConflict());
        input.runs().count(input.run(), insert ? CREATED : UPDATED, change.pendingCustomer() || change.pendingConflict());
    }

    private void countUnchanged(Input input, Seen seen) {
        var source = seen.source();
        var support = seen.support();
        var owners = relations.owners(support.id());
        boolean unreviewed = !input.hash().equals(source.reviewedHash()) && sources.hasManualDivergence(support, owners, source);
        if (unreviewed) sources.flagManualDivergence(support.id());
        input.runs().count(input.run(), UNCHANGED, unreviewed || source.pending());
    }

    private void verify(Item item, Seen seen) {
        var support = seen.support() == null ? null : supports.read(seen.support().id(), true).orElse(null);
        var source = sources.find(item.danh(), true).orElse(null);
        if (!Objects.equals(support, seen.support()) || !Objects.equals(source, seen.source())) {
            throw PresalesRules.versionConflict();
        }
    }

    private String number(Item item, Stored support) {
        if (support != null && item.danh().equals(support.supportNo())) return support.supportNo();
        Long occupied = supports.idByNumber(item.danh());
        if (occupied == null) return item.danh();
        if (support != null) return support.supportNo();
        throw numberConflict();
    }

    private static boolean unchanged(Input input, Seen seen) {
        return seen.source() != null && input.hash().equals(seen.source().hash())
                && input.item().danh().equals(seen.support().supportNo());
    }

    private static boolean retryable(RuntimeException failure) {
        return failure instanceof ConcurrencyFailureException || failure instanceof OaIssueReferences.RetryArchive
                || failure instanceof DuplicateKeyException duplicate && PresalesMapper.numberConflict(duplicate)
                || failure instanceof ApiException api && "VERSION_CONFLICT".equals(api.errorCode());
    }

    private static ApiException numberConflict() {
        return new ApiException(HttpStatus.CONFLICT, "OA_SUPPORT_NO_CONFLICT", "OA 单号已被其他售前记录占用");
    }

    private static Failure describe(RuntimeException failure) {
        if (failure instanceof DuplicateKeyException duplicate && PresalesMapper.numberConflict(duplicate)) failure = numberConflict();
        if (failure instanceof ApiException api) return new Failure(api.errorCode(), api.getMessage());
        String reason = "售前记录、档案或来源写入失败";
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql) {
                reason += "（数据库错误 " + sql.getErrorCode() + "，SQLState " + sql.getSQLState() + "）";
                break;
            }
        }
        return new Failure("ITEM_WRITE_FAILED", reason);
    }

    private void fail(Input input, String stage, String code, String reason) {
        var item = input.item();
        try {
            writes.executeWithoutResult(tx -> {
                input.token().check();
                input.runs().fail(input.run(), item.danh(), item.numbers(), String.join("、", item.values("GUIDRQ")),
                        stage, code, reason, item.rows().toString());
            });
            LOG.warn("OA presales sync {} item failed stage={} errorCode={}", input.run(), stage, code);
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (RuntimeException failure) {
            throw new IllegalStateException("无法保存失败明细和计数，已停止处理本批", failure);
        }
    }

    private record Seen(Source source, Stored support) {
        boolean historicalClosure() {
            return OaPresalesLifecycle.historicallyClosed(support, source);
        }
    }
    private record Input(OaSyncRunMapper runs, long run, CurrentUser actor, Item item, Token token, Cache cache, String hash) {}
    private record Failure(String code, String reason) {}
}
