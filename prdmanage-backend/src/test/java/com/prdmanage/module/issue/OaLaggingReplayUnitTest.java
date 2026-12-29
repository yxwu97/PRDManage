package com.prdmanage.module.issue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.issue.IssueMapper.Stored;
import com.prdmanage.module.issue.OaIssueSourceMapper.Applied;
import com.prdmanage.module.issue.OaIssueSourceMapper.Flags;
import com.prdmanage.module.issue.OaIssueSourceMapper.Mapping;
import com.prdmanage.module.issue.OaIssueSourceMapper.Product;
import com.prdmanage.module.issue.OaIssueSourceMapper.Result;
import com.prdmanage.module.issue.OaIssueSourceMapper.Source;
import com.prdmanage.module.system.OperationAudit;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class OaLaggingReplayUnitTest {
    private static final long RUN = 1L;
    private static final CurrentUser ACTOR = new CurrentUser(2L, "TEST", "测试管理员", true);
    private static final OaSyncSettingsService.Settings CONFIG = new OaSyncSettingsService.Settings(
            true, "http://127.0.0.1:8877/TuShu/getWorkflowInfo", "2026-11-20", 20, 3L, 0L, "BSCM04");
    private final OaSyncRunMapper runs = mock(OaSyncRunMapper.class);
    private final OaIssueSyncApplier applier = mock(OaIssueSyncApplier.class);
    private final AtomicReference<Runnable> scheduled = new AtomicReference<>();

    @Test
    void processesFetchedItemsBeforeCountingAndReplayingMissedDanhs() {
        var service = service(List.of("OLD-1", "OLD-2"));
        runScheduled(service);
        var order = inOrder(runs, applier);
        order.verify(runs).applying(RUN, 3, 2);
        order.verify(applier, times(2)).apply(eq(RUN), eq(ACTOR), eq(CONFIG), any(), any(), isNull());
        order.verify(applier).laggingDanhs(Set.of("LIVE"));
        order.verify(runs).replaying(RUN, 2);
        order.verify(applier).applyLagging(eq(RUN), eq(ACTOR), eq(CONFIG), eq("OLD-1"), any(), isNull());
        order.verify(applier).applyLagging(eq(RUN), eq(ACTOR), eq(CONFIG), eq("OLD-2"), any(), isNull());
        order.verify(runs).finish(RUN, null);
    }

    @Test
    void stopsBeforeTheNextReplayItemWhenCancelled() {
        var service = service(List.of("OLD-1", "OLD-2"));
        doAnswer(invocation -> {
            service.cancel(RUN, ACTOR);
            return null;
        }).when(applier).applyLagging(eq(RUN), eq(ACTOR), eq(CONFIG), eq("OLD-1"), any(), isNull());
        runScheduled(service);
        verify(runs).replaying(RUN, 2);
        verify(applier, never()).applyLagging(eq(RUN), eq(ACTOR), eq(CONFIG), eq("OLD-2"), any(), isNull());
        verify(runs).finish(RUN, "同步已中断");
    }

    @Test
    void keepsOriginalBatchCountWhenThereIsNoLaggingSource() {
        runScheduled(service(List.of()));
        verify(runs, never()).replaying(eq(RUN), anyInt());
        verify(runs).finish(RUN, null);
    }

    @Test
    void savesLaggingMappingInTimestampPreservingModeAndSkipsAnAlreadyUpgradedSource() {
        var sources = mock(OaIssueSourceMapper.class);
        var mapper = mock(IssueMapper.class);
        var actual = new OaIssueSyncApplier(null, mapper, null, sources, null, null, null, transactions(), mock(OperationAudit.class));
        var token = new OaWorkflowClient.Token();
        var rows = JsonNodeFactory.instance.arrayNode();
        rows.addObject().put("DANH", "OLD-1");
        var item = OaIssueBatch.group(rows, token).getFirst();
        var applied = new Applied(null, null, null, Product.NONE);
        var flags = new Flags(false, false, false, false);
        var source = new Source(4L, item.digest(), applied, flags, false, false, 4, Mapping.EMPTY);
        var issue = mock(Stored.class);
        when(issue.id()).thenReturn(4L);
        when(issue.issueNo()).thenReturn("OLD-1");
        when(issue.status()).thenReturn(IssueTypes.Status.CLOSED);
        when(mapper.read(eq(4L), anyBoolean())).thenReturn(Optional.of(issue));
        when(sources.find(eq("OLD-1"), anyBoolean())).thenReturn(Optional.of(source));
        when(sources.laggingRawRows("OLD-1")).thenReturn(Optional.of(rows), Optional.empty());
        actual.applyLagging(RUN, ACTOR, CONFIG, "OLD-1", token, null);
        actual.applyLagging(RUN, ACTOR, CONFIG, "OLD-1", token, null);
        verify(sources).save(false, 4L, item, item.digest(), applied, Mapping.EMPTY, flags, true);
        verify(sources).count(RUN, Result.UPDATED, false);
        verify(sources).count(RUN, Result.UNCHANGED, false);
    }

    @Test
    void excludesFetchedDanhsAndRecordsMalformedRowsAsReplayFailure() {
        var sources = mock(OaIssueSourceMapper.class);
        var actual = new OaIssueSyncApplier(null, null, null, sources, null, null, null, transactions(), mock(OperationAudit.class));
        when(sources.laggingDanhs()).thenReturn(List.of("OLD-1", "LIVE", "OLD-2"));
        assertThat(actual.laggingDanhs(Set.of("LIVE"))).containsExactly("OLD-1", "OLD-2");
        when(sources.laggingRawRows("OLD-1")).thenReturn(Optional.of(JsonNodeFactory.instance.objectNode()));
        actual.applyLagging(RUN, ACTOR, CONFIG, "OLD-1", new OaWorkflowClient.Token(), null);
        verify(sources).fail(eq(RUN), any(), eq("REPLAY"), eq("ITEM_WRITE_FAILED"), any());
    }

    private OaSyncRunService service(List<String> lagging) {
        var client = mock(OaWorkflowClient.class);
        var settings = mock(OaSyncSettingsService.class);
        var executor = mock(ExecutorService.class);
        when(executor.submit(any(Runnable.class))).thenAnswer(invocation -> {
            scheduled.set(invocation.getArgument(0));
            return mock(Future.class);
        });
        when(settings.validatedForRun(null)).thenReturn(CONFIG);
        when(runs.create(ACTOR.id(), CONFIG)).thenReturn(RUN);
        var rows = JsonNodeFactory.instance.arrayNode();
        rows.addObject().put("DANH", "LIVE");
        rows.addObject().put("DANH", "LIVE");
        rows.addObject();
        when(client.fetch(eq(CONFIG), any())).thenReturn(rows);
        when(applier.group(eq(rows), any())).thenReturn(OaIssueBatch.group(rows, new OaWorkflowClient.Token()));
        when(applier.laggingDanhs(Set.of("LIVE"))).thenReturn(lagging);
        return new OaSyncRunService(runs, settings, client, applier, executor, mock(OperationAudit.class), transactions(),
                mock(com.prdmanage.module.performance.review.ReviewCoverageReconciler.class));
    }

    private void runScheduled(OaSyncRunService service) {
        service.start(ACTOR, null);
        scheduled.get().run();
    }

    private static TransactionTemplate transactions() {
        var manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        return new TransactionTemplate(manager);
    }
}
