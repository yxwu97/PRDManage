package com.prdmanage.module.issue;

import com.prdmanage.common.ApiException;
import com.prdmanage.module.export.ExportFileWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class OaSyncFailureExport {
    private final OaSyncRunMapper runs;
    public OaSyncFailureExport(OaSyncRunMapper runs) { this.runs = runs; }

    public OaSyncRunMapper.Snapshot requireExportable(long runId) {
        var run = runs.get(runId);
        if (!run.failureExportable()) {
            throw new ApiException(HttpStatus.CONFLICT, "OA_FAILURES_UNAVAILABLE", "批次仍在运行或没有可导出的失败记录");
        }
        return run;
    }

    public void write(OaSyncRunMapper.Snapshot run, OutputStream output) throws IOException {
        try (var book = new SXSSFWorkbook(100)) {
            book.setCompressTempFiles(true);
            var rows = new Rows(book, "BSAL05".equals(run.workflowType()));
            String runId = String.valueOf(run.runId());
            long after = 0;
            List<OaSyncRunMapper.Failure> failures;
            do {
                failures = runs.failures(run.runId(), after);
                for (var failure : failures) {
                    rows.write(runId, failure.danh(), failure.rowNumbers(), failure.archiveDate(),
                            failure.stage(), failure.errorCode(), failure.reason());
                    after = failure.id();
                }
            } while (!failures.isEmpty());
            if (run.batchError() != null) {
                rows.write(runId, "", "", "", "BATCH", "BATCH_FAILED", run.batchError());
            }
            book.write(output);
        }
    }

    private static final class Rows {
        private static final String[] HEADER = {"批次号", "OA 单号", "原始行号", "归档日期", "阶段", "错误码", "原因"};
        private static final int[] WIDTHS = {14, 24, 24, 20, 16, 26, 58};
        private final SXSSFWorkbook book;
        private final CellStyle text;
        private Sheet sheet;
        private int index;

        private final boolean applicationDate;

        Rows(SXSSFWorkbook book, boolean applicationDate) {
            this.applicationDate = applicationDate;
            this.book = book;
            var font = book.createFont();
            font.setFontName("宋体");
            text = book.createCellStyle();
            text.setFont(font);
            newSheet();
        }

        private void newSheet() {
            sheet = book.createSheet("失败明细" + (book.getNumberOfSheets() + 1));
            sheet.createFreezePane(0, 1);
            var header = sheet.createRow(0);
            for (int i = 0; i < HEADER.length; i++) {
                var cell = header.createCell(i);
                cell.setCellValue(i == 3 && applicationDate ? "申请日期" : HEADER[i]);
                cell.setCellStyle(text);
                sheet.setColumnWidth(i, WIDTHS[i] * 256);
            }
            index = 1;
        }

        void write(String... values) {
            // Invalid OA numbers and grouped row numbers may exceed an Excel cell; continue on the next row.
            int[] offsets = new int[values.length];
            boolean remaining;
            do {
                if (index == 1_048_576) newSheet();
                var row = sheet.createRow(index++);
                remaining = false;
                for (int i = 0; i < values.length; i++) {
                    String value = values[i] == null ? "" : values[i];
                    int start = offsets[i];
                    int end = Math.min(value.length(), start + 32_766);
                    if (end < value.length() && Character.isHighSurrogate(value.charAt(end - 1))) end--;
                    var cell = row.createCell(i);
                    cell.setCellStyle(text);
                    cell.setCellValue(ExportFileWriter.safeText(value.substring(start, end)));
                    offsets[i] = end;
                    remaining |= end < value.length();
                }
            } while (remaining);
        }
    }
}
