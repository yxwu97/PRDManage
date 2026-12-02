package com.prdmanage.module.rd.imp;

import com.prdmanage.common.ApiException;
import com.prdmanage.module.export.ExportFileWriter;
import com.prdmanage.module.rd.imp.RdImportTypes.Failure;
import java.io.IOException;
import java.io.OutputStream;
import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
class RdProjectImportFailureExport {
    private static final int LIMIT = 256;
    private static final String[] HEADER = {"Sheet 名称", "原始行号", "记录类型", "工作内容", "父记录", "错误码", "失败原因"};
    private final RdProjectImportService imports;
    private final RdProjectImportMapper mapper;

    RdProjectImportFailureExport(RdProjectImportService imports, RdProjectImportMapper mapper) {
        this.imports = imports;
        this.mapper = mapper;
    }

    void requireExportable(long id) {
        if (!imports.get(id).failureExportable()) {
            throw new ApiException(HttpStatus.CONFLICT, "IMPORT_FAILURES_UNAVAILABLE", "批次未完成或没有可导出的失败记录");
        }
    }

    void write(long id, OutputStream output) throws IOException {
        try (var workbook = new SXSSFWorkbook(100)) {
            workbook.setCompressTempFiles(true);
            try {
                writeRows(id, workbook);
                workbook.write(output);
            } finally {
                workbook.dispose();
            }
        }
    }

    private void writeRows(long id, SXSSFWorkbook book) {
        int sheetNumber = 1;
        int rowNumber = 1;
        var sheet = book.createSheet("失败明细");
        writeText(sheet.createRow(0), HEADER);
        long cursor = 0;
        while (true) {
            var failures = mapper.failures(id, cursor, LIMIT);
            if (failures.isEmpty()) return;
            for (var failure : failures) {
                if (rowNumber == SpreadsheetVersion.EXCEL2007.getMaxRows()) {
                    sheet = book.createSheet("失败明细 " + ++sheetNumber);
                    writeText(sheet.createRow(0), HEADER);
                    rowNumber = 1;
                }
                writeFailure(sheet.createRow(rowNumber++), failure);
                cursor = failure.id();
            }
        }
    }

    private static void writeFailure(Row row, Failure failure) {
        writeText(row, failure.sheetName(), "", failure.recordKind().name(), failure.workContent(),
                failure.parentName(), failure.errorCode(), failure.reason());
        if (failure.rowNumber() != null) row.getCell(1).setCellValue(failure.rowNumber());
    }

    private static void writeText(Row row, String... values) {
        int limit = SpreadsheetVersion.EXCEL2007.getMaxTextLength();
        for (int index = 0; index < values.length; index++) {
            String value = ExportFileWriter.safeText(values[index] == null ? "" : values[index]);
            row.createCell(index).setCellValue(value.length() > limit ? value.substring(0, limit) : value);
        }
    }
}
