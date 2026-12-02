package com.prdmanage.module.rd.imp;

import static com.prdmanage.module.rd.imp.RdImportTypes.*;

import com.prdmanage.module.file.DocumentImportFiles;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;
import org.apache.poi.openxml4j.exceptions.InvalidFormatException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFClientAnchor;
import org.apache.poi.xssf.usermodel.XSSFPicture;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

@Component
class RdProjectImportWorkbookParser {
    private static final String WORK = "工作内容";
    private static final String PARENT = "父记录";
    private static final String PLANNED = "预计完成时间";
    private static final String ACTUAL = "实际完成时间";
    private static final String STATUS = "事项状态";
    private static final String OWNER = "责任人";
    private static final String ASSISTANT = "协助人";
    private static final String REVIEWER = "检查人";
    private static final String REMARKS = "备注";
    private static final String ATTACHMENT = "附件";
    private static final Set<String> REQUIRED = Set.of(WORK, STATUS, OWNER, ASSISTANT, PLANNED, ACTUAL, REMARKS);
    private static final Set<String> OPTIONAL = Set.of(PARENT, REVIEWER);

    List<SheetSpec> parse(Path file, Path stage) throws IOException {
        preflightMedia(file);
        var formatter = new DataFormatter(Locale.ROOT);
        formatter.setUseCachedValuesForFormulaCells(true);
        var result = new ArrayList<SheetSpec>();
        try (var workbook = new XSSFWorkbook(file.toFile())) {
            for (var sheet : workbook) {
                result.add(parseSheet((XSSFSheet) sheet, formatter, stage, workbook.isDate1904()));
            }
        } catch (InvalidFormatException failure) {
            throw new IOException("Invalid workbook format", failure);
        }
        return List.copyOf(result);
    }

    private static void preflightMedia(Path file) throws IOException {
        try (var archive = new ZipFile(file.toFile())) {
            for (var entry : archive.stream().filter(item -> !item.isDirectory()
                    && item.getName().startsWith("xl/media/")).toList()) {
                DocumentImportFiles.requireSize(entry.getSize());
                try (var input = archive.getInputStream(entry)) {
                    DocumentImportFiles.copyLimited(input, OutputStream.nullOutputStream());
                }
            }
        }
    }

    static SheetName sheetName(String name) {
        String[] parts = name.split("[-－]", -1);
        if (parts.length < 2) return null;
        int manager = parts.length == 2 ? 1 : parts.length - 2;
        String project = String.join("-", java.util.Arrays.copyOf(parts, manager)).strip();
        return project.isEmpty() ? null : new SheetName(project, parts[manager].strip(),
                parts.length == 2 ? "" : parts[parts.length - 1].strip());
    }

    private SheetSpec parseSheet(XSSFSheet sheet, DataFormatter formatter, Path stage, boolean date1904) throws IOException {
        String name = sheet.getSheetName();
        Header header = header(sheet, formatter);
        SheetName info = sheetName(name);
        if (header == null) {
            return new SheetSpec(name, info, List.of(), "IMPORT_HEADER_NOT_FOUND", "前 20 行没有包含全部必填列的表头");
        }
        List<Row> rows = dataRows(sheet, header, formatter);
        var media = pictures(sheet, rows, stage);
        Map<String, Integer> lastReference = new HashMap<>();
        for (var row : rows) {
            String parent = value(row, header, formatter, PARENT);
            if (!parent.isEmpty()) lastReference.put(parent, row.getRowNum());
        }
        List<RowSpec> output = new ArrayList<>(rows.size());
        for (var row : rows) {
            String work = value(row, header, formatter, WORK);
            Kind kind = lastReference.getOrDefault(work, -1) > row.getRowNum() ? Kind.PACKAGE : Kind.TASK;
            var attachments = attachments(row, header, formatter, media.getOrDefault(row.getRowNum(), List.of()), work);
            output.add(rowSpec(row, header, formatter, date1904, kind, attachments));
        }
        return info == null ? new SheetSpec(name, null, List.copyOf(output), "INVALID_SHEET_NAME",
                "工作表名称须为项目名称-责任人，末尾可附内部编号") : new SheetSpec(name, info, List.copyOf(output), null, null);
    }

    private static Header header(XSSFSheet sheet, DataFormatter formatter) {
        for (int number = 0; number < 20; number++) {
            Row row = sheet.getRow(number);
            if (row == null) continue;
            Map<String, Integer> columns = new LinkedHashMap<>();
            List<Integer> attachments = new ArrayList<>();
            for (Cell cell : row) {
                String name = text(cell, formatter);
                if (ATTACHMENT.equals(name)) attachments.add(cell.getColumnIndex());
                if (REQUIRED.contains(name) || OPTIONAL.contains(name)) columns.putIfAbsent(name, cell.getColumnIndex());
            }
            if (columns.keySet().containsAll(REQUIRED)) return new Header(number, columns, attachments);
        }
        return null;
    }

    private static List<Row> dataRows(XSSFSheet sheet, Header header, DataFormatter formatter) {
        var rows = new ArrayList<Row>();
        for (int index = header.number() + 1; index <= sheet.getLastRowNum(); index++) {
            Row row = sheet.getRow(index);
            if (row == null || value(row, header, formatter, WORK).isEmpty()) break;
            rows.add(row);
        }
        return rows;
    }

    private static RowSpec rowSpec(Row row, Header header, DataFormatter format, boolean date1904, Kind kind,
                                   List<Attachment> attachments) {
        Map<String, String> raw = new LinkedHashMap<>();
        header.columns().forEach((name, column) -> raw.put(name, text(row.getCell(column), format)));
        for (int index = 0; index < header.attachments().size(); index++) {
            raw.put(ATTACHMENT + (index == 0 ? "" : "-" + (index + 1)),
                    text(row.getCell(header.attachments().get(index)), format));
        }
        return new RowSpec(row.getRowNum() + 1, kind, raw.get(WORK), raw.getOrDefault(PARENT, ""), raw.get(STATUS),
                raw.get(OWNER), raw.get(ASSISTANT), raw.getOrDefault(REVIEWER, ""), raw.get(REMARKS),
                date(row.getCell(header.columns().get(PLANNED)), format, date1904),
                date(row.getCell(header.columns().get(ACTUAL)), format, date1904), attachments, Map.copyOf(raw));
    }

    private static DateValue date(Cell cell, DataFormatter format, boolean date1904) {
        String input = text(cell, format);
        if (input.isEmpty()) return new DateValue(null, null);
        try {
            var type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
            LocalDate date = type == CellType.NUMERIC && DateUtil.isValidExcelDate(cell.getNumericCellValue())
                    ? DateUtil.getLocalDateTime(cell.getNumericCellValue(), date1904).toLocalDate()
                    : LocalDate.parse(input);
            return date.getYear() >= 1000 && date.getYear() <= 9999 ? new DateValue(date, null)
                    : new DateValue(null, input);
        } catch (DateTimeParseException | ArithmeticException failure) {
            return new DateValue(null, input);
        }
    }

    private static List<Attachment> attachments(Row row, Header header, DataFormatter format,
                                                List<EmbeddedMedia> media, String work) {
        Map<String, Attachment> references = new LinkedHashMap<>();
        for (int column : header.attachments()) {
            var cell = row.getCell(column);
            if (cell == null) continue;
            var link = cell.getHyperlink() == null ? null : cell.getHyperlink().getAddress();
            for (String token : text(cell, format).split(",")) {
                String name = token.strip();
                if (!name.isEmpty()) references.merge(name, new Attachment(name, link, null),
                        (first, next) -> first.link() == null ? next : first);
            }
        }
        return pairAttachments(references, media, work);
    }

    private static List<Attachment> pairAttachments(Map<String, Attachment> references, List<EmbeddedMedia> media,
                                                    String work) {
        var result = new ArrayList<Attachment>(references.size() + media.size());
        int next = 0;
        for (var item : references.values()) {
            var embedded = next < media.size() && isImage(item.name()) ? media.get(next++) : null;
            result.add(new Attachment(item.name(), item.link(), embedded));
        }
        while (next < media.size()) {
            var image = media.get(next++);
            result.add(new Attachment(work + "-内嵌图-" + next + "." + image.extension(), null, image));
        }
        return List.copyOf(result);
    }

    private static Map<Integer, List<EmbeddedMedia>> pictures(XSSFSheet sheet, List<Row> rows, Path stage)
            throws IOException {
        var drawing = sheet.getDrawingPatriarch();
        if (drawing == null || rows.isEmpty()) return Map.of();
        int first = rows.getFirst().getRowNum();
        int last = rows.getLast().getRowNum();
        var ordered = drawing.getShapes().stream().filter(XSSFPicture.class::isInstance).map(XSSFPicture.class::cast)
                .filter(picture -> picture.getClientAnchor() != null)
                .filter(picture -> picture.getClientAnchor().getRow1() >= first && picture.getClientAnchor().getRow1() <= last)
                .sorted(Comparator.comparing(XSSFPicture::getClientAnchor,
                        Comparator.comparingInt(XSSFClientAnchor::getCol1).thenComparingInt(XSSFClientAnchor::getDx1)
                                .thenComparingInt(XSSFClientAnchor::getDy1))).toList();
        var result = new HashMap<Integer, List<EmbeddedMedia>>();
        for (var picture : ordered) {
            var data = picture.getPictureData();
            Path path = Files.createTempFile(stage, "embedded-", ".part");
            try (var input = data.getPackagePart().getInputStream(); var output = Files.newOutputStream(path)) {
                DocumentImportFiles.copyLimited(input, output);
            }
            result.computeIfAbsent(picture.getClientAnchor().getRow1(), key -> new ArrayList<>())
                    .add(new EmbeddedMedia(path, data.suggestFileExtension()));
        }
        return result;
    }

    private static boolean isImage(String name) {
        return name.toLowerCase(Locale.ROOT).matches(".*\\.(png|jpe?g|gif|webp|bmp|tiff?|svg|ico|heic|avif|wmf|emf|pict)$");
    }

    private static String value(Row row, Header header, DataFormatter format, String column) {
        var index = header.columns().get(column);
        return index == null ? "" : text(row.getCell(index), format);
    }

    private static String text(Cell cell, DataFormatter format) {
        return format.formatCellValue(cell).strip();
    }

    private record Header(int number, Map<String, Integer> columns, List<Integer> attachments) {}
}
