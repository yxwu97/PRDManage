package com.prdmanage.module.rd.imp;

import static com.prdmanage.module.rd.imp.RdImportTypes.Status.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.rd.imp.RdImportTypes.RdImportRun;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.multipart.MultipartFile;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfEnvironmentVariable(named = "PRD_RD_IMPORT_IT", matches = "true")
class RdProjectImportIntegrationTest {
    private static final String DB = "prdmanage_rd_import_it";
    private static final String API = "/api/rd-projects/imports";
    private static final long MAX = 52_428_800L;
    private static final Path SAMPLE = Path.of("..", "data", "研发项目", "研发项目.xlsx");
    private static final Path ORIGINALS = SAMPLE.resolveSibling("研发项目-FILE");
    private static Path files;

    @Autowired JdbcTemplate jdbc;
    @Autowired RdProjectImportService service;
    @Autowired MockMvc mvc;
    @Autowired BusinessClock clock;
    private CurrentUser actor;
    private boolean fixtureStarted;

    @DynamicPropertySource
    static void isolate(DynamicPropertyRegistry props) throws IOException {
        assertThat(System.getenv("PRD_DB_NAME")).isEqualTo(DB);
        int db = isolatedPort("PRD_DB_PORT", 13327, 3306);
        int redis = isolatedPort("PRD_REDIS_PORT", 16327, 6379);
        files = Files.createTempDirectory("prd-rd-import-it-");
        props.add("spring.datasource.url", () -> "jdbc:mysql://127.0.0.1:" + db + "/" + DB
                + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true");
        props.add("spring.data.redis.host", () -> "127.0.0.1");
        props.add("spring.data.redis.port", () -> redis);
        props.add("prdmanage.redis-prefix", () -> "rd-import-it-" + UUID.randomUUID() + ":");
        props.add("prdmanage.files.root", files::toString);
        props.add("prdmanage.files.cleanup-interval", () -> "PT24H");
    }

    private static int isolatedPort(String variable, int workspace, int ordinary) {
        String value = System.getenv(variable);
        assertThat(value).matches("[1-9][0-9]{0,4}");
        int port = Integer.parseInt(value);
        assertThat(port).isBetween(1024, 65_535).isNotIn(workspace, ordinary);
        return port;
    }

    @BeforeAll
    void verifyIsolatedSchema() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo(DB);
        assertThat(count("SELECT COUNT(*) FROM t_rd_project")).isZero();
        assertThat(count("SELECT COUNT(*) FROM t_rd_project_import_run")).isZero();
        assertThat(count("SELECT COUNT(*) FROM t_document")).isZero();
        assertThat(count("SELECT COUNT(*) FROM t_file")).isZero();
        assertThat(count("SELECT COUNT(*) FROM t_user WHERE is_system_admin=FALSE")).isZero();
        var id = jdbc.queryForObject("SELECT id FROM t_user WHERE is_system_admin=TRUE ORDER BY id LIMIT 1", Long.class);
        actor = new CurrentUser(id, "admin", "验收", true);
        fixtureStarted = true;
    }

    @AfterAll
    void removePrivateFiles() throws IOException {
        try {
            if (fixtureStarted) cleanDatabase();
        } finally {
            if (files != null) {
                try (var paths = Files.walk(files)) {
                    for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
                }
            }
        }
    }

    private void cleanDatabase() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo(DB);
        jdbc.update("DELETE FROM t_rd_project_import_failure");
        jdbc.update("DELETE FROM t_rd_project_import_run");
        jdbc.update("UPDATE t_document SET current_version_id=NULL");
        jdbc.update("DELETE FROM t_document_version");
        jdbc.update("DELETE FROM t_document");
        jdbc.update("DELETE FROM t_file");
        jdbc.update("DELETE FROM t_rd_task_participant");
        jdbc.update("DELETE FROM t_rd_task");
        jdbc.update("DELETE FROM t_rd_task_package");
        jdbc.update("DELETE FROM t_rd_project_member");
        jdbc.update("UPDATE t_rd_project SET parent_id=NULL");
        jdbc.update("DELETE FROM t_rd_project");
        jdbc.update("DELETE FROM t_operation_log WHERE action IN ('IMPORT_CREATE','IMPORT_UPDATE')");
        jdbc.update("DELETE r FROM t_user_role r JOIN t_user u ON u.id=r.user_id WHERE NOT u.is_system_admin");
        jdbc.update("DELETE FROM t_user WHERE NOT is_system_admin");
        jdbc.update("DELETE FROM t_number_sequence WHERE sequence_key=?", "RD_PROJECT_" + clock.businessDate().getYear());
        jdbc.update("UPDATE t_number_sequence SET next_value=1 WHERE sequence_key IN ('RD_TASK','RD_TASK_PACKAGE')");
    }

    @Test @Order(1)
    void importsSampleWithStableAttachmentIdentitiesAndOriginals() throws Exception {
        var workbook = part("file", SAMPLE);
        var first = run(workbook);
        assertThat(first).extracting(RdImportRun::status, RdImportRun::sheetCount, RdImportRun::processedSheets,
                        RdImportRun::totalRows, RdImportRun::processedRows, RdImportRun::succeededCount, RdImportRun::failedCount)
                .containsExactly(SUCCEEDED, 32, 32, 616, 616, 616, 0);
        assertThat(first.createdProjectCount()).isEqualTo(32);
        assertThat(first.createdPackageCount()).isEqualTo(64);
        assertThat(first.importedDocumentCount()).isEqualTo(6);
        var thumbs = jdbc.queryForList("SELECT id FROM t_document ORDER BY id", Long.class);
        assertThat(thumbs).hasSize(6);
        assertProjects();

        var original = run(workbook, sampleZip());
        assertThat(original.status()).isEqualTo(SUCCEEDED);
        assertThat(original.createdProjectCount() + original.createdPackageCount() + original.createdTaskCount()).isZero();
        assertThat(original.importedDocumentCount()).isEqualTo(12);
        assertThat(count("SELECT COUNT(*) FROM t_document")).isEqualTo(12);
        assertThat(count("SELECT COUNT(*) FROM t_document_version")).isEqualTo(18);
        var upgraded = jdbc.queryForList("""
                SELECT d.id FROM t_document d JOIN t_document_version v ON d.current_version_id=v.id
                WHERE v.version_no='v1.1' ORDER BY d.id
                """, Long.class);
        assertThat(upgraded).containsExactlyElementsOf(thumbs);
        assertThat(count("SELECT COUNT(DISTINCT target_id) FROM t_document WHERE target_type='RD_TASK'")).isEqualTo(8);
        assertThat(run(workbook).importedDocumentCount()).isZero();
        assertThat(run(workbook, sampleZip()).importedDocumentCount()).isZero();
        assertThat(count("SELECT COUNT(*) FROM t_document_version")).isEqualTo(18);
        assertDownload();
    }

    private void assertProjects() {
        String prefix = "RD-" + clock.businessDate().getYear() + "-";
        var numbers = jdbc.queryForList("SELECT project_no FROM t_rd_project ORDER BY project_no", String.class);
        assertThat(numbers).containsExactlyElementsOf(java.util.stream.IntStream.rangeClosed(1, 32)
                .mapToObj(n -> prefix + String.format(Locale.ROOT, "%04d", n)).toList());
        assertThat(count("SELECT COUNT(*) FROM t_rd_project WHERE description='内部编号：270331' AND name='猎户盘点机器人'")).isOne();
        assertThat(count("""
                SELECT COUNT(*) FROM t_rd_project p WHERE NOT EXISTS
                    (SELECT 1 FROM t_rd_task t WHERE t.project_id=p.id)
                """)).isEqualTo(11);
        assertThat(count("""
                SELECT COUNT(*) FROM t_rd_project p WHERE NOT EXISTS
                    (SELECT 1 FROM t_rd_project_member m WHERE m.project_id=p.id AND m.user_id=p.manager_id)
                """)).isZero();
        assertThat(count("""
                SELECT COUNT(*) FROM t_rd_project p
                WHERE NOT(p.start_date <=>(SELECT MIN(planned_end_date) FROM t_rd_task WHERE project_id=p.id))
                   OR NOT(p.planned_end_date <=>(SELECT MAX(planned_end_date) FROM t_rd_task WHERE project_id=p.id))
                   OR NOT(p.actual_end_date <=>(SELECT MAX(actual_end_date) FROM t_rd_task WHERE project_id=p.id))
                """)).isZero();
    }

    private void assertDownload() throws Exception {
        var document = jdbc.queryForMap("""
                SELECT d.id,d.current_version_id,f.size_bytes FROM t_document d
                JOIN t_document_version v ON v.id=d.current_version_id JOIN t_file f ON f.id=v.file_id
                WHERE f.media_type='image/png' LIMIT 1
                """);
        String root = "/api/documents/" + document.get("id") + "/versions/" + document.get("current_version_id");
        byte[] bytes = mvc.perform(get(root + "/download").with(admin())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(bytes.length).isEqualTo(((Number) document.get("size_bytes")).intValue());
        mvc.perform(get(root + "/preview").with(admin())).andExpect(status().isOk());
    }

    @Test @Order(2)
    void rejectsLimitsAndMixedUploadsBeforeAnyBatchWrite() throws Exception {
        int state = count("SELECT COUNT(*) FROM t_rd_project_import_run");
        try (var paths = Files.walk(ORIGINALS)) {
            var oversized = paths.filter(Files::isRegularFile).filter(p -> p.toString().endsWith(".bin")).findFirst().orElseThrow();
            assertThatThrownBy(() -> service.start(actor, part("file", SAMPLE), List.of(new DiskPart("attachments", oversized))))
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.errorCode()).isEqualTo("PAYLOAD_TOO_LARGE"));
        }
        var zip = zipEntry(MAX + 1, "oversized.bin");
        assertThat(zip.getSize()).isLessThan(MAX);
        assertThatThrownBy(() -> service.start(actor, part("file", SAMPLE), List.of(zip)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.errorCode()).isEqualTo("PAYLOAD_TOO_LARGE"));
        assertThatThrownBy(() -> service.start(actor, part("file", SAMPLE), List.of(zip,
                new MockMultipartFile("attachments", "test.txt", "text/plain", new byte[]{1}))))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.errorCode()).isEqualTo("INVALID_IMPORT_ATTACHMENTS"));
        var media = new MockMultipartFile("file", "oversized-image.xlsx", "application/octet-stream",
                zipEntry(MAX + 1, "xl/media/image1.png").getBytes());
        assertThatThrownBy(() -> service.start(actor, media, List.of()))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.errorCode()).isEqualTo("PAYLOAD_TOO_LARGE"));
        assertThat(count("SELECT COUNT(*) FROM t_rd_project_import_run")).isEqualTo(state);
        var boundary = Files.createTempFile("prd-rd-boundary-", ".bin");
        try (var random = new RandomAccessFile(boundary.toFile(), "rw")) {
            random.setLength(MAX);
            assertThat(run(book("边界项目-边界人员"), new DiskPart("attachments", boundary)).status()).isEqualTo(SUCCEEDED);
            random.setLength(MAX + 1);
            assertThatThrownBy(() -> service.start(actor, book("边界项目-边界人员"), List.of(new DiskPart("attachments", boundary))))
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.errorCode()).isEqualTo("PAYLOAD_TOO_LARGE"));
        } finally {
            Files.deleteIfExists(boundary);
        }
    }

    @Test @Order(3)
    void keepsReadonlyProjectsAndExportsBadRowsWithDateRecalculation() throws Exception {
        var input = book("合成项目-验收人员-010",
                new String[]{"未匹配父记录", "已搁置", "合成责任", "", "2026-11-10", "2026-11-12", "备注", "", "不存在"},
                new String[]{"非法状态", "未知状态"},
                new String[]{"非法日期", "待开始", "", "", "2026-02-30"});
        var result = run(input);
        assertThat(result.status()).isEqualTo(PARTIAL_FAILED);
        assertThat(result.succeededCount()).isOne();
        assertThat(result.failedCount()).isEqualTo(2);
        assertThat(count("""
                SELECT COUNT(*) FROM t_rd_task WHERE name='未匹配父记录' AND package_id IS NULL
                   AND description LIKE '%【父记录-未检索到：不存在】%' AND status='ON_HOLD'
                """)).isOne();
        assertFailures(result.runId());
        var id = jdbc.queryForObject("SELECT id FROM t_rd_project WHERE name='合成项目'", Long.class);
        var cleared = run(book("合成项目-验收人员-010", new String[]{"未匹配父记录", "待开始"}));
        assertThat(cleared.updatedTaskCount()).isOne();
        assertThat(count("""
                SELECT COUNT(*) FROM t_rd_project
                WHERE id=? AND start_date IS NULL AND planned_end_date IS NULL AND actual_end_date IS NULL
                """, id)).isOne();
        jdbc.update("UPDATE t_rd_project SET status='CLOSED', start_date='2000-01-01' WHERE id=?", id);
        assertReadOnly(input, id, "PROJECT_READ_ONLY");
        jdbc.update("UPDATE t_rd_project SET status='IN_PROGRESS',archived_at=UTC_TIMESTAMP(3),archived_by=? WHERE id=?", actor.id(), id);
        assertReadOnly(input, id, "OBJECT_ARCHIVED");
        long parent = jdbc.queryForObject("SELECT id FROM t_rd_project WHERE name='边界项目'", Long.class);
        jdbc.update("UPDATE t_rd_project SET archived_at=UTC_TIMESTAMP(3),archived_by=? WHERE id=?", actor.id(), parent);
        jdbc.update("UPDATE t_rd_project SET archived_at=NULL,archived_by=NULL,parent_id=? WHERE id=?", parent, id);
        assertReadOnly(input, id, "OBJECT_ARCHIVED");
    }

    private void assertReadOnly(MockMultipartFile input, long project, String code) throws InterruptedException {
        long before = jdbc.queryForObject("SELECT version FROM t_rd_project WHERE id=?", Long.class, project);
        int taskRows = count("SELECT COUNT(*) FROM t_rd_task WHERE project_id=?", project);
        var failed = run(input);
        assertThat(failed.status()).isEqualTo(FAILED);
        assertThat(failed.processedRows()).isEqualTo(3);
        assertThat(failed.processedSheets()).isOne();
        assertThat(failed.createdProjectCount()).isZero();
        assertThat(count("SELECT COUNT(*) FROM t_rd_project WHERE id=? AND start_date='2000-01-01' AND version=?", project, before)).isOne();
        assertThat(count("SELECT COUNT(*) FROM t_rd_task WHERE project_id=?", project)).isEqualTo(taskRows);
        assertThat(jdbc.queryForObject("SELECT error_code FROM t_rd_project_import_failure WHERE run_id=?", String.class, failed.runId())).isEqualTo(code);
    }

    private void assertFailures(long id) throws Exception {
        var request = mvc.perform(get(API + "/" + id + "/failures.xlsx").with(admin()))
                .andExpect(request().asyncStarted()).andReturn();
        byte[] content = mvc.perform(asyncDispatch(request)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsByteArray();
        try (var xlsx = new XSSFWorkbook(new ByteArrayInputStream(content))) {
            var sheet = xlsx.getSheetAt(0);
            assertThat(sheet.getLastRowNum()).isEqualTo(2);
            assertThat(sheet.getRow(1).getCell(1).getNumericCellValue()).isEqualTo(3);
            assertThat(sheet.getRow(1).getCell(3).getStringCellValue()).isEqualTo("非法状态");
            assertThat(sheet.getRow(1).getCell(6).getStringCellValue()).contains("未知事项状态");
            assertThat(sheet.getRow(2).getCell(6).getStringCellValue()).contains("不是有效日期");
        }
    }

    @Test @Order(4)
    void authorizesAllFourAdminEndpoints() throws Exception {
        var admin = admin();
        var nonAdmin = authentication(new UsernamePasswordAuthenticationToken(
                new CurrentUser(actor.id(), "reader", "普通用户", false), null, List.of()));
        for (String endpoint : List.of("/latest", "/1", "/1/failures.xlsx")) {
            mvc.perform(get(API + endpoint)).andExpect(status().isUnauthorized());
            mvc.perform(get(API + endpoint).with(nonAdmin)).andExpect(status().isForbidden());
        }
        var input = book("权限项目-验收人员");
        mvc.perform(multipart(API).file(input)).andExpect(status().isUnauthorized());
        mvc.perform(multipart(API).file(input).with(nonAdmin)).andExpect(status().isForbidden());
        mvc.perform(get(API + "/latest").with(admin)).andExpect(status().isOk());
        long initial = jdbc.queryForObject("SELECT MIN(id) FROM t_rd_project_import_run", Long.class);
        mvc.perform(get(API + "/" + initial).with(admin)).andExpect(status().isOk());
        mvc.perform(get(API + "/" + initial + "/failures.xlsx").with(admin)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.data.errorCode").value("IMPORT_FAILURES_UNAVAILABLE"));
        mvc.perform(multipart(API).file(input).with(admin)).andExpect(status().isOk());
        await(service.latest().runId());
    }

    @Test @Order(5)
    void copiesReadableDocumentToNewFileAndRollsBackOversizedHistoricalSource() throws Exception {
        var source = book("源附件项目-源人员", new String[]{"源附件任务", "待开始", "", "", "", "", "", "project-source.txt"});
        var external = new MockMultipartFile("attachments", "project-source.txt", "text/plain", "原件".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(run(source, external).importedDocumentCount()).isOne();
        var recipient = book("副本附件项目-验收人员", new String[]{"复制验收", "待开始", "", "", "", "", "", "project-source.txt"});
        assertThat(run(recipient).importedDocumentCount()).isOne();
        var keys = jdbc.queryForList("""
                SELECT CAST(f.storage_key AS CHAR) FROM t_document d
                JOIN t_document_version v ON v.id=d.current_version_id JOIN t_file f ON f.id=v.file_id
                WHERE d.name='project-source.txt' ORDER BY d.id
                """, String.class);
        assertThat(keys).hasSize(2).doesNotHaveDuplicates();
        assertThat(Files.readAllBytes(files.resolve(keys.get(0)))).isEqualTo(Files.readAllBytes(files.resolve(keys.get(1))));
        for (String key : keys) {
            try (var random = new RandomAccessFile(files.resolve(key).toFile(), "rw")) { random.setLength(MAX + 1); }
        }
        var faulty = book("超限旧文件项目-验收人员",
                new String[]{"应回滚任务", "进行中", "应回滚人员", "", "", "", "", "new-first.txt,project-source.txt"});
        int previous = count("SELECT COUNT(*) FROM t_file");
        long fileCount;
        try (var contents = Files.list(files)) { fileCount = contents.count(); }
        var fresh = new MockMultipartFile("attachments", "new-first.txt", "text/plain", new byte[]{64});
        var failed = run(faulty, fresh);
        assertThat(failed.failedCount()).isOne();
        assertThat(count("SELECT COUNT(*) FROM t_rd_task WHERE name='应回滚任务'")).isZero();
        assertThat(count("SELECT COUNT(*) FROM t_user WHERE display_name='应回滚人员'")).isZero();
        assertThat(count("SELECT COUNT(*) FROM t_file")).isEqualTo(previous);
        try (var contents = Files.list(files)) { assertThat(contents.count()).isEqualTo(fileCount); }
        assertThat(jdbc.queryForObject("SELECT error_code FROM t_rd_project_import_failure WHERE run_id=?",
                String.class, failed.runId())).isEqualTo("PAYLOAD_TOO_LARGE");
    }

    private RequestPostProcessor admin() {
        return authentication(new UsernamePasswordAuthenticationToken(actor, null,
                List.of(new SimpleGrantedAuthority("ROLE_SYSTEM_ADMIN"))));
    }

    private RdImportRun run(MultipartFile workbook, MultipartFile... attachments) throws InterruptedException {
        return await(service.start(actor, workbook, List.of(attachments)).runId());
    }

    private RdImportRun await(long id) throws InterruptedException {
        long deadline = System.nanoTime() + java.time.Duration.ofSeconds(45).toNanos();
        RdImportRun result = service.get(id);
        while (!result.status().terminal() && System.nanoTime() < deadline) {
            Thread.sleep(50);
            result = service.get(id);
        }
        assertThat(result.status().terminal()).isTrue();
        if (result.failedCount() > 0) {
            System.out.println("RD import failure codes: " + jdbc.queryForList("""
                    SELECT error_code,COUNT(*) total FROM t_rd_project_import_failure WHERE run_id=? GROUP BY error_code
                    """, id));
        }
        return result;
    }

    private int count(String sql, Object... params) {
        return jdbc.queryForObject(sql, Integer.class, params);
    }

    private static MockMultipartFile part(String field, Path path) throws IOException {
        return new MockMultipartFile(field, path.getFileName().toString(), "application/octet-stream", Files.readAllBytes(path));
    }

    private static MockMultipartFile sampleZip() throws IOException {
        var output = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(output); var paths = Files.walk(ORIGINALS)) {
            for (Path path : paths.filter(Files::isRegularFile).sorted().toList()) {
                if (path.getFileName().toString().startsWith(".") || Files.size(path) > MAX) continue;
                zip.putNextEntry(new ZipEntry(ORIGINALS.relativize(path).toString()));
                Files.copy(path, zip);
                zip.closeEntry();
            }
        }
        return new MockMultipartFile("attachments", "sample.zip", "application/zip", output.toByteArray());
    }

    private static MockMultipartFile zipEntry(long size, String path) throws IOException {
        var output = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(output)) {
            zip.putNextEntry(new ZipEntry(path));
            byte[] zeros = new byte[8192];
            while (size > 0) {
                int count = (int) Math.min(size, zeros.length);
                zip.write(zeros, 0, count);
                size -= count;
            }
        }
        return new MockMultipartFile("attachments", "oversized.zip", "application/zip", output.toByteArray());
    }

    private static MockMultipartFile book(String name, String[]... values) throws IOException {
        var output = new ByteArrayOutputStream();
        try (var book = new XSSFWorkbook()) {
            var sheet = book.createSheet(name);
            writeRow(sheet.createRow(0), RdProjectImportParserTest.HEAD);
            for (int i = 0; i < values.length; i++) writeRow(sheet.createRow(i + 1), values[i]);
            book.write(output);
        }
        return new MockMultipartFile("file", "sample.xlsx", "application/octet-stream", output.toByteArray());
    }

    private static void writeRow(org.apache.poi.ss.usermodel.Row row, String[] values) {
        for (int i = 0; i < values.length; i++) row.createCell(i).setCellValue(values[i]);
    }

    private record DiskPart(String name, Path path) implements MultipartFile {
        @Override public String getName() { return name; }
        @Override public String getOriginalFilename() { return path.getFileName().toString(); }
        @Override public String getContentType() { return "application/octet-stream"; }
        @Override public boolean isEmpty() { return getSize() == 0; }
        @Override public long getSize() {
            try { return Files.size(path); }
            catch (IOException e) { throw new UncheckedIOException(e); }
        }
        @Override public byte[] getBytes() throws IOException { return Files.readAllBytes(path); }
        @Override public InputStream getInputStream() throws IOException { return Files.newInputStream(path); }
        @Override public void transferTo(File destination) throws IOException { Files.copy(path, destination.toPath()); }
    }
}
