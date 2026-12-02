package com.prdmanage.module.rd.imp;

import static com.prdmanage.module.rd.imp.RdImportTypes.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.prdmanage.common.ApiException;
import com.prdmanage.module.rd.RdTypes.TaskStatus;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Base64;
import org.apache.poi.common.usermodel.HyperlinkType;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFClientAnchor;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RdProjectImportParserTest {
    static final String[] HEAD = {"工作内容", "事项状态", "责任人", "协助人", "预计完成时间", "实际完成时间",
            "备注", "附件", "父记录", "附件", "检查人"};
    static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a9FAAAAAASUVORK5CYII=");
    @TempDir Path temp;

    @Test
    void splitsSheetNamesAndMapsStatusesAndPeople() {
        assertThat(RdProjectImportWorkbookParser.sheetName(" 项目－负责人 ")).isEqualTo(new SheetName("项目", "负责人", ""));
        assertThat(RdProjectImportWorkbookParser.sheetName(" 研发-项目-负责人-024 ")).isEqualTo(new SheetName("研发-项目", "负责人", "024"));
        assertThat(RdProjectImportWorkbookParser.sheetName("项目")).isNull();
        assertThat(RdProjectImportWorkbookParser.sheetName("-负责人")).isNull();
        assertThat(people(" 赵一，钱二,孙三、李四，赵一")).containsExactly("赵一", "钱二", "孙三", "李四");
        assertThat(java.util.stream.Stream.of("", "待开始", "进行中", "已延迟", "已搁置", "已完成", "已取消")
                .map(RdImportTypes::taskStatus)).containsExactly(TaskStatus.NOT_STARTED, TaskStatus.NOT_STARTED,
                TaskStatus.IN_PROGRESS, TaskStatus.IN_PROGRESS, TaskStatus.ON_HOLD, TaskStatus.COMPLETED, TaskStatus.CANCELLED);
        assertThatThrownBy(() -> taskStatus("未知")).isInstanceOf(ApiException.class);
    }

    @Test
    void recognizesPackageOnlyFromLaterRowsAndStopsOnBlankWork() throws Exception {
        var file = temp.resolve("dates.xlsx");
        try (var book = new XSSFWorkbook(); var output = Files.newOutputStream(file)) {
            var sheet = book.createSheet("项目-负责人");
            var header = sheet.createRow(3);
            for (int i = 0; i < HEAD.length; i++) header.createCell(i).setCellValue(HEAD[i]);
            var pack = sheet.createRow(4);
            pack.createCell(0).setCellValue("任务包");
            var task = sheet.createRow(5);
            task.createCell(0).setCellValue("任务");
            task.createCell(8).setCellValue("任务包");
            task.createCell(4).setCellValue(LocalDate.of(2026, 11, 29));
            task.createCell(5).setCellValue("2026-12-01");
            sheet.createRow(7).createCell(0).setCellValue("忽略");
            book.write(output);
        }
        var sheet = new RdProjectImportWorkbookParser().parse(file, temp).getFirst();
        assertThat(sheet.rows()).extracting(RowSpec::kind).containsExactly(Kind.PACKAGE, Kind.TASK);
        assertThat(sheet.rows().getLast().planned().require("计划")).isEqualTo(LocalDate.of(2026, 11, 29));
        assertThat(sheet.rows().getLast().actual().require("实际")).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(sheet.rows().getLast().number()).isEqualTo(6);
    }

    @Test
    void pairsSameRowImagesByAnchorAndPreservesCommaAndDirectoryLink() throws Exception {
        var file = temp.resolve("media.xlsx");
        try (var book = new XSSFWorkbook(); var output = Files.newOutputStream(file)) {
            var sheet = book.createSheet("项目-负责人");
            var header = sheet.createRow(0);
            for (int i = 0; i < HEAD.length; i++) header.createCell(i).setCellValue(HEAD[i]);
            var row = sheet.createRow(1);
            row.createCell(0).setCellValue("附件任务");
            var text = row.createCell(7);
            text.setCellValue("a，文件+.png,b.png");
            var link = book.getCreationHelper().createHyperlink(HyperlinkType.FILE);
            link.setAddress("项目-负责人/附件/任务/");
            text.setHyperlink(link);
            row.createCell(9).setCellValue("说明.pdf");
            picture(book, sheet, 1000, new byte[]{2, 2, 2});
            picture(book, sheet, 100, new byte[]{1, 1, 1});
            book.write(output);
        }
        var attachments = new RdProjectImportWorkbookParser().parse(file, temp).getFirst().rows().getFirst().attachments();
        assertThat(attachments).extracting(Attachment::name).containsExactly("a，文件+.png", "b.png", "说明.pdf");
        assertThat(attachments.getFirst().link()).endsWith("/");
        assertThat(Files.readAllBytes(attachments.getFirst().embedded().path())).containsExactly(1, 1, 1);
        assertThat(Files.readAllBytes(attachments.get(1).embedded().path())).containsExactly(2, 2, 2);
        assertThat(attachments.getLast().embedded()).isNull();
    }

    private static void picture(XSSFWorkbook book, org.apache.poi.xssf.usermodel.XSSFSheet sheet, int offset, byte[] bytes) {
        var anchor = new XSSFClientAnchor(offset, 0, 0, 0, 9, 1, 10, 2);
        sheet.createDrawingPatriarch().createPicture(anchor, book.addPicture(bytes, Workbook.PICTURE_TYPE_PNG));
    }
}
