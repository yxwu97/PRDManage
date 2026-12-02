package com.prdmanage.module.issue;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.system.OperationAudit;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class OaSyncRunService {
    record Started(long runId, boolean reused) {}

    private static final Logger LOG = LoggerFactory.getLogger(OaSyncRunService.class);
    private final OaSyncRunMapper runs;
    private final OaSyncSettingsService settings;
    private final OaWorkflowClient client;
    private final OaIssueSyncApplier applier;
    private final ExecutorService executor;
    private final OperationAudit audit;
    private final TransactionTemplate tx;
    private Active active;

    OaSyncRunService(OaSyncRunMapper runs, OaSyncSettingsService settings, OaWorkflowClient client,
                     OaIssueSyncApplier applier, @Qualifier("oaSyncExecutor") ExecutorService executor,
                     OperationAudit audit, TransactionTemplate tx) {
        this.runs = runs;
        this.settings = settings;
        this.client = client;
        this.applier = applier;
        this.executor = executor;
        this.audit = audit;
        this.tx = tx;
    }

    @Bean(destroyMethod = "shutdown")
    static ExecutorService oaSyncExecutor() {
        return Executors.newSingleThreadExecutor(Thread.ofPlatform().name("oa-issue-sync").factory());
    }

    @PostConstruct
    void recover() {
        runs.recover();
    }

    synchronized Started start(CurrentUser actor, String overrideStartDate) {
        OaSyncSettingsService.validateOverrideStartDate(overrideStartDate);
        flushFinished();
        if (active != null) return new Started(active.id, true);
        Active task = tx.execute(status -> {
            var config = settings.validatedForRun(overrideStartDate);
            long id = runs.create(actor.id(), config);
            audit.record(actor.id(), "OA_SYNC_RUN", id, "START");
            return new Active(id, actor, config);
        });
        active = task;
        try {
            task.future = executor.submit(() -> execute(task));
        } catch (RejectedExecutionException e) {
            complete(task, "同步任务未能调度");
        }
        return new Started(task.id, false);
    }

    synchronized OaSyncRunMapper.Snapshot cancel(long id, CurrentUser actor) {
        flushFinished();
        Active task = active;
        if (task == null || task.id != id || task.stopping) return runs.get(id);
        String reason = "管理员 " + actor.displayName() + " 已手动停止同步";
        tx.executeWithoutResult(status -> {
            audit.record(actor.id(), "OA_SYNC_RUN", id, "CANCEL");
            if (task.claimed) runs.stopping(id, reason);
            else runs.finish(id, reason);
        });
        task.stopping = true;
        task.token.cancel();
        if (!task.claimed) {
            task.future.cancel(false);
            active = null;
        }
        return runs.get(id);
    }

    synchronized OaSyncRunMapper.Snapshot get(long id) {
        flushFinished();
        return runs.get(id);
    }

    synchronized OaSyncRunMapper.Snapshot latest() {
        flushFinished();
        return runs.latest();
    }

    private void execute(Active task) {
        String error = "同步工作线程提前退出";
        try {
            synchronized (this) {
                if (active != task) return;
                task.token.check();
                task.claimed = true;
                runs.fetching(task.id);
            }
            var rows = client.fetch(task.settings, task.token);
            var items = applier.group(rows, task.token);
            task.token.check();
            runs.applying(task.id, rows.size(), items.size());
            applyItems(task, items);
            error = null;
        } catch (CancellationException e) {
            error = "同步已中断";
        } catch (IllegalStateException e) {
            error = e.getMessage() == null ? "同步执行失败" : e.getMessage();
        } catch (RuntimeException e) {
            error = "无法完成同步，请检查服务连接及批次记录";
            LOG.error("OA sync {} stopped ({})", task.id, e.getClass().getSimpleName());
        } catch (Error e) {
            error = "同步工作线程异常退出（" + e.getClass().getSimpleName() + "）";
            LOG.error("OA sync {} aborted ({})", task.id, e.getClass().getName());
            throw e;
        } finally {
            synchronized (this) {
                if (active == task) complete(task, error);
            }
        }
    }

    private void applyItems(Active task, List<OaIssueBatch.Item> items) {
        var references = applier.newCache();
        var fetchedDanhs = new HashSet<String>();
        for (var item : items) {
            task.token.check();
            if (OaIssueBatch.validDanh(item.danh())) fetchedDanhs.add(item.danh());
            applier.apply(task.id, task.actor, task.settings, item, task.token, references);
        }
        task.token.check();
        var lagging = applier.laggingDanhs(fetchedDanhs);
        if (lagging.isEmpty()) return;
        task.token.check();
        runs.replaying(task.id, lagging.size());
        for (String danh : lagging) {
            task.token.check();
            applier.applyLagging(task.id, task.actor, task.settings, danh, task.token, references);
        }
    }

    // Keep the slot if terminal persistence fails. The next query/start retries the same terminal write.
    private void complete(Active task, String error) {
        task.finished = true;
        task.finishError = error;
        flushFinished();
    }

    private void flushFinished() {
        if (active != null && active.finished) {
            runs.finish(active.id, active.finishError);
            active = null;
        }
    }

    @PreDestroy
    void shutdown() {
        synchronized (this) {
            if (active != null) active.token.cancel();
            executor.shutdown();
        }
        try {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) executor.shutdownNow();
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private static final class Active {
        final long id;
        final CurrentUser actor;
        final OaSyncSettingsService.Settings settings;
        final OaWorkflowClient.Token token = new OaWorkflowClient.Token();
        Future<?> future;
        boolean claimed;
        boolean stopping;
        boolean finished;
        String finishError;
        Active(long id, CurrentUser actor, OaSyncSettingsService.Settings settings) {
            this.id = id;
            this.actor = actor;
            this.settings = settings;
        }
    }
}
