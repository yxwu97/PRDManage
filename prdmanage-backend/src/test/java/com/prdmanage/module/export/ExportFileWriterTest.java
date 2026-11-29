package com.prdmanage.module.export;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class ExportFileWriterTest {

    private final ExportFileWriter writer = new ExportFileWriter();

    private final ExportAdapter.ExportRows rows = new ExportAdapter.ExportRows(List.of("内容", "ID"),
            List.of(List.of("  =SUM(1,1)", "9223372036854775807"),
                    List.of("中文,\"换行\n说明", "42"),
                    List.of("\t@SUM(1,1)", "1")));

    @Test
    void protectsCsvAgainstFormulaParsingAndEscapesText() throws Exception {
        var output = new ByteArrayOutputStream();
        writer.write(ExportRequest.Format.CSV, rows, output);
        assertThat(output.toString(StandardCharsets.UTF_8)).startsWith("\ufeff")
                .contains("\"'  =SUM(1,1)\",\"9223372036854775807\"")
                .contains("\"'\t@SUM(1,1)\",\"1\"")
                .contains("\"中文,\"\"换行\n说明\",\"42\"");
    }

    @Test
    void storesFormulaLikeValuesAndLongIdsAsSpreadsheetText() throws Exception {
        var output = new ByteArrayOutputStream();
        writer.write(ExportRequest.Format.XLSX, rows, output);
        try (var result = new XSSFWorkbook(new ByteArrayInputStream(output.toByteArray()))) {
            var row = result.getSheetAt(0).getRow(1);
            assertThat(row.getCell(0).getCellType()).isEqualTo(CellType.STRING);
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("'  =SUM(1,1)");
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("9223372036854775807");
        }
    }
}
