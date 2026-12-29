package com.prdmanage.module.presales;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.issue.OaSyncFailureExport;
import com.prdmanage.module.issue.OaSyncRunMapper;
import com.prdmanage.module.issue.OaSyncSettingsService;
import com.prdmanage.module.issue.OaWorkflowClient;
import com.prdmanage.module.system.OperationAudit;
import com.prdmanage.module.presales.PresalesTypes.Workflow;
import com.prdmanage.module.presales.OaPresalesSettingsService.Mode;
import java.util.ArrayList;
import java.util.EnumMap;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class OaPresalesSyncRunService {
    @org.springframework.beans.factory.annotation.Autowired
    private com.prdmanage.module.performance.review.ReviewCoverageReconciler reviewCoverage;
    record Started(long runId, boolean reused) {}

    private static final Logger LOG = LoggerFactory.getLogger(OaPresalesSyncRunService.class);
    private final OaSyncRunMapper runs;
    private final OaPresalesSettingsService settings;
    private final OaWorkflowClient client;
    private final OaPresalesSyncApplier applier;
    private final ExecutorService executor;
    private final OperationAudit audit;
    private final TransactionTemplate tx;
    private final EnumMap<Workflow, Active> slots = new EnumMap<>(Workflow.class);

    OaPresalesSyncRunService(JdbcClient jdbc, BusinessClock clock, ObjectMapper json, OaPresalesSettingsService settings,
                             OaWorkflowClient client, OaPresalesSyncApplier applier,
                             @Qualifier("presalesOaSyncExecutor") ExecutorService executor,
                             OperationAudit audit, TransactionTemplate tx) {
        this.runs = OaSyncRunMapper.forPresales(jdbc, clock, json);
        this.settings = settings;
        this.client = client;
        this.applier = applier;
        this.executor = executor;
        this.audit = audit;
        this.tx = tx;
    }

    @Bean(destroyMethod = "shutdown")
    static ExecutorService presalesOaSyncExecutor() {
        return Executors.newFixedThreadPool(Workflow.values().length, Thread.ofPlatform().name("oa-support-sync-", 1).factory());
    }

    @PostConstruct
    void recover() {
        runs.recover();
    }

    synchronized Started start(CurrentUser actor, Workflow flow, Mode mode, String overrideStartDate) {
        OaSyncSettingsService.validateOverrideStartDate(overrideStartDate);
        return launch(actor,flow,mode,overrideStartDate,null,null);
    }

    synchronized Started startScheduled(CurrentUser actor,Workflow flow,long round,OaPresalesSettingsService.Settings snapshot) {
        return launch(actor,flow,Mode.DEFAULT,null,round,snapshot);
    }

    private Started launch(CurrentUser actor,Workflow flow,Mode mode,String overrideStartDate,Long round,
                           OaPresalesSettingsService.Settings snapshot) {
        flushFinished(flow);
        if (slots.containsKey(flow)) return new Started(slots.get(flow).id, true);
        Active task = tx.execute(status -> {
            var config = round==null ? settings.validatedForRun(flow, mode, overrideStartDate) : snapshot;
            Long existing = runs.activeSupportId(flow.name());
            if (existing != null) return new Active(existing, actor, null);
            long id = runs.createSupport(actor.id(), config);
            if (round!=null) runs.bind(round,flow.name(),id,actor.id());
            audit.record(actor.id(), "PRESALES_OA_SYNC_RUN", id, round==null?"START":"SCHEDULED");
            return new Active(id, actor, config);
        });
        if (task.settings == null) return new Started(task.id, true);
        slots.put(flow, task);
        try {
            task.future = executor.submit(() -> execute(task));
        } catch (RejectedExecutionException e) {
            complete(task, "同步任务未能调度");
        }
        return new Started(task.id, false);
    }

    synchronized OaSyncRunMapper.Snapshot cancel(long id, CurrentUser actor, Workflow flow) {
        flushFinished(flow);
        Active task = slots.get(flow);
        if (task == null || task.id != id || task.stopping) return runs.supportRun(id, flow.name());
        String reason = "管理员 " + actor.displayName() + " 已手动停止同步";
        tx.executeWithoutResult(status -> {
            audit.record(actor.id(), "PRESALES_OA_SYNC_RUN", id, "CANCEL");
            if (task.claimed) runs.stopping(id, reason);
            else runs.finish(id, reason);
        });
        task.stopping = true;
        task.token.cancel();
        if (!task.claimed) {
            task.future.cancel(false);
            slots.remove(flow);
        }
        return runs.supportRun(id, flow.name());
    }

    synchronized OaSyncRunMapper.Snapshot get(long id, Workflow flow) {
        return runs.supportRun(id, flow.name());
    }

    synchronized OaSyncRunMapper.Snapshot latest(Workflow flow) {
        return runs.latestSupport(flow.name());
    }

    OaSyncFailureExport failureExport() {
        return new OaSyncFailureExport(runs);
    }

    private void execute(Active task) {
        String error = "同步工作线程提前退出";
        try {
            synchronized (this) {
                if (slots.get(task.flow()) != task) return;
                task.token.check();
                task.claimed = true;
                runs.fetching(task.id);
            }
            var rows = client.fetch(task.settings, task.token);
            var items = OaPresalesBatch.group(rows, task.token, task.flow());
            task.token.check();
            runs.applying(task.id, rows.size(), items.size());
            var references = applier.newCache();
            for (var item : items) {
                task.token.check();
                var pending = applier.apply(runs, task.id, task.actor, item, task.token, references);
                if (pending != null) task.dates.add(pending);
            }
            task.token.check();
            error = null;
        } catch (CancellationException e) {
            error = "同步已中断";
        } catch (IllegalStateException e) {
            error = e.getMessage() == null ? "同步执行失败" : e.getMessage();
        } catch (RuntimeException e) {
            error = "无法完成同步，请检查服务连接及批次记录";
            LOG.error("OA presales sync {} stopped ({})", task.id, e.getClass().getSimpleName());
        } catch (Error e) {
            error = "同步工作线程异常退出（" + e.getClass().getSimpleName() + "）";
            LOG.error("OA presales sync {} aborted ({})", task.id, e.getClass().getName());
            throw e;
        } finally {
            synchronized (this) {
                if (slots.get(task.flow()) == task) complete(task, error);
            }
        }
    }

    // Keep the slot if terminal persistence fails. Only background work and explicit commands retry.
    private void complete(Active task, String error) {
        task.finished = true;
        task.finishError = error;
        flushFinished(task.flow());
    }

    @Scheduled(fixedDelay = 5000)
    synchronized void retryCompletion() {
        for (var flow : Workflow.values()) flushFinished(flow);
    }

    private void flushFinished(Workflow flow) {
        Active active = slots.get(flow);
        if (active != null && active.finished) {
            try {
                tx.executeWithoutResult(status -> {
                    if (!runs.finish(active.id, active.finishError)) return;
                    if (!active.dates.isEmpty() && "SUCCEEDED".equals(runs.supportRun(active.id, flow.name()).status())) {
                        applier.publishDates(active.id, active.actor, active.dates);
                    }
                    reviewCoverage.finished(flow.name(), active.id);
                });
                slots.remove(flow);
            } catch (RuntimeException failure) {
                LOG.warn("OA presales sync {} terminal write will retry ({})", active.id, failure.getClass().getSimpleName());
            }
        }
    }

    @PreDestroy
    void shutdown() {
        synchronized (this) {
            slots.values().forEach(task -> task.token.cancel());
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
        final OaPresalesSettingsService.Settings settings;
        final OaWorkflowClient.Token token = new OaWorkflowClient.Token();
        final ArrayList<OaPresalesSyncApplier.PendingDate> dates = new ArrayList<>();
        Future<?> future;
        boolean claimed;
        boolean stopping;
        boolean finished;
        String finishError;
        Workflow flow() { return Workflow.valueOf(settings.workflowType()); }

        Active(long id, CurrentUser actor, OaPresalesSettingsService.Settings settings) {
            this.id = id;
            this.actor = actor;
            this.settings = settings;
        }
    }
}
