package com.prdmanage.module.rd.imp;

import static com.prdmanage.module.rd.imp.RdImportTypes.*;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

@Service
class RdProjectImportService {
    private static final Logger LOG = LoggerFactory.getLogger(RdProjectImportService.class);

    private final RdProjectImportMapper runs;
    private final RdProjectImportWorkbookParser parser;
    private final RdProjectImportRowApplier rows;
    private final TransactionTemplate tx;
    private final BusinessClock clock;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("rd-project-import").factory());

    RdProjectImportService(RdProjectImportMapper runs, RdProjectImportWorkbookParser parser,
                           RdProjectImportRowApplier rows, TransactionTemplate tx, BusinessClock clock) {
        this.runs = runs;
        this.parser = parser;
        this.rows = rows;
        this.tx = tx;
        this.clock = clock;
    }

    @PostConstruct
    void recoverInterrupted() {
        runs.recover(clock.utcDateTime());
    }

    RdImportRun start(CurrentUser actor, MultipartFile workbook, List<MultipartFile> attachments) {
        var stage = RdImportStaging.prepare(workbook, attachments);
        long id;
        List<SheetSpec> sheets;
        try {
            sheets = parse(stage);
            int records = sheets.stream().mapToInt(sheet -> sheet.rows().size()).sum();
            id = runs.create(actor.id(), stage.fileName, sheets.size(), records, clock.utcDateTime());
        } catch (RuntimeException failure) {
            stage.close();
            throw failure;
        }
        try {
            executor.execute(new ImportJob(id, actor, stage, sheets));
        } catch (RejectedExecutionException failure) {
            stage.close();
            runs.finish(id, "导入工作线程未能启动", clock.utcDateTime());
        }
        return get(id);
    }

    private List<SheetSpec> parse(RdImportStaging stage) {
        try {
            return parser.parse(stage.workbook, stage.directory);
        } catch (ApiException rejected) {
            throw rejected;
        } catch (IOException | RuntimeException failure) {
            throw invalid("INVALID_IMPORT_WORKBOOK", "无法读取 .xlsx 工作簿，请检查文件内容");
        }
    }

    RdImportRun get(long id) {
        return runs.get(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "导入批次不存在"));
    }

    RdImportRun latest() {
        return runs.latest().orElse(null);
    }

    private void execute(long id, CurrentUser actor, RdImportStaging stage, List<SheetSpec> sheets) {
        String batchError = "导入工作线程中断";
        try (stage) {
            batchError = null;
            for (var sheet : sheets) {
                if (Thread.currentThread().isInterrupted()) {
                    batchError = "导入工作线程中断，可重新提交原工作簿";
                    break;
                }
                String sheetError = importSheet(id, actor, sheet, stage);
                if (batchError == null) batchError = sheetError;
            }
        } catch (RuntimeException error) {
            batchError = "导入批次执行中断，请检查批次明细";
            LOG.error("RD import run {} failed with {}", id, error.getClass().getSimpleName());
        } catch (Error fatal) {
            batchError = "导入工作线程异常退出";
            throw fatal;
        } finally {
            runs.finish(id, batchError, clock.utcDateTime());
        }
    }

    private String importSheet(long run, CurrentUser actor, SheetSpec sheet, RdImportStaging stage) {
        runs.currentSheet(run, sheet.name());
        if (sheet.errorCode() != null) {
            skipSheet(run, sheet, sheet.errorCode(), sheet.reason());
            return null;
        }
        long project;
        try {
            project = rows.project(run, actor, sheet.info());
        } catch (RuntimeException failure) {
            var reason = explain(failure, "无法读取或创建研发项目");
            skipSheet(run, sheet, reason.code(), reason.message());
            return null;
        }
        for (var row : sheet.rows()) {
            if (Thread.currentThread().isInterrupted()) return "导入工作线程中断，可重新提交原工作簿";
            try {
                rows.apply(run, actor, project, sheet.name(), row, stage.originals);
            } catch (RuntimeException failure) {
                var reason = explain(failure, "本行写入失败，请检查项目、任务、人员或附件数据");
                recordFailure(run, sheet.name(), row, reason, 1);
            }
        }
        try {
            rows.recalculate(project, run);
            return null;
        } catch (RuntimeException failure) {
            var reason = explain(failure, "无法重新计算项目日期");
            recordFailure(run, sheet.name(), null, reason, 0);
            return "存在项目日期刷新失败，请检查失败明细";
        }
    }

    private void skipSheet(long run, SheetSpec sheet, String code, String reason) {
        tx.executeWithoutResult(status -> {
            runs.failure(run, sheet.name(), null, code, reason, sheet.rows().size());
            runs.sheetFinished(run);
        });
    }

    private void recordFailure(long run, String sheet, RowSpec row, Reason reason, int consumedRows) {
        tx.executeWithoutResult(status -> runs.failure(run, sheet, row, reason.code(), reason.message(), consumedRows));
    }

    private static Reason explain(RuntimeException failure, String fallback) {
        if (failure instanceof ApiException api) return new Reason(api.errorCode(), api.getMessage());
        LOG.warn("RD import write failed with {}", failure.getClass().getSimpleName());
        return new Reason("IMPORT_WRITE_FAILED", fallback);
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) cancelQueued();
        } catch (InterruptedException failure) {
            cancelQueued();
            Thread.currentThread().interrupt();
        }
    }

    private void cancelQueued() {
        for (Runnable queued : executor.shutdownNow()) {
            ((ImportJob) queued).cancel();
        }
    }

    private final class ImportJob implements Runnable {
        private final long id;
        private final CurrentUser actor;
        private final RdImportStaging stage;
        private final List<SheetSpec> sheets;

        ImportJob(long id, CurrentUser actor, RdImportStaging stage, List<SheetSpec> sheets) {
            this.id = id;
            this.actor = actor;
            this.stage = stage;
            this.sheets = sheets;
        }

        @Override
        public void run() {
            execute(id, actor, stage, sheets);
        }

        void cancel() {
            stage.close();
            try {
                runs.finish(id, "导入排队期间服务已停止，可重新提交原工作簿", clock.utcDateTime());
            } catch (RuntimeException failure) {
                LOG.warn("RD queued import run {} cancellation could not be saved", id);
            }
        }
    }

    private record Reason(String code, String message) {}
}
