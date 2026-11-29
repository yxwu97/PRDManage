package com.prdmanage.module.export;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Component;

@Component
public class ExportFileWriter {
    private static final java.util.regex.Pattern LEADING_SPACE = java.util.regex.Pattern.compile("^[\\p{javaWhitespace}\\p{Z}\\p{Cf}]*");

    void write(ExportRequest.Format format, ExportAdapter.ExportRows content, OutputStream output) throws IOException {
        if (format == ExportRequest.Format.XLSX) {
            xlsx(content, output);
            return;
        }
        var csv = new BufferedWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8));
        csv.write('\ufeff');
        csvRow(csv, content.columns());
        for (var row : content.rows()) {
            csvRow(csv, row);
        }
        csv.flush();
    }

    private static void xlsx(ExportAdapter.ExportRows content, OutputStream output) throws IOException {
        try (var workbook = new SXSSFWorkbook(100)) {
            workbook.setCompressTempFiles(true);
            var sheet = workbook.createSheet("数据");
            xlsxRow(sheet.createRow(0), content.columns());
            int index = 1;
            for (var row : content.rows()) {
                xlsxRow(sheet.createRow(index++), row);
            }
            workbook.write(output);
        }
    }

    private static void xlsxRow(Row row, List<?> values) {
        for (int index = 0; index < values.size(); index++) {
            row.createCell(index).setCellValue(safeText(cellText(values.get(index))));
        }
    }

    private static void csvRow(BufferedWriter csv, List<?> values) throws IOException {
        for (int index = 0; index < values.size(); index++) {
            if (index > 0) {
                csv.write(',');
            }
            String value = cellText(values.get(index));
            csv.write('"');
            csv.write(safeText(value).replace("\"", "\"\""));
            csv.write('"');
        }
        csv.write("\r\n");
    }

    private static String cellText(Object value) {
        return value == null ? "" : value.toString();
    }

    public static String safeText(String value) {
        if (value.isEmpty()) {
            return value;
        }
        String stripped = LEADING_SPACE.matcher(value).replaceFirst("");
        boolean control = "\t\r\n".indexOf(value.charAt(0)) >= 0;
        if (control || !stripped.isEmpty() && "=+-@＝＋－＠".indexOf(stripped.charAt(0)) >= 0) {
            return "'" + value;
        }
        return value;
    }
}
