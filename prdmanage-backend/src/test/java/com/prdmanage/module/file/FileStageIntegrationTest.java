package com.prdmanage.module.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessAdapter;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.sequence.NumberSequenceService;
import com.prdmanage.module.sequence.SequenceKey;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.filter.OncePerRequestFilter;

@EnabledIfEnvironmentVariable(named = "PRD_S2_IT", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"prdmanage.files.cleanup-interval=PT24H", "prdmanage.files.purge-lease=PT1M"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FileStageIntegrationTest {

    private static final CurrentUser ADMIN = new CurrentUser(910101, "S2ADMIN", "文件验收管理员", true);
    private static final CurrentUser OTHER = new CurrentUser(910102, "S2OTHER", "文件验收用户", false);
    private static final long PROJECT = 910103;
    private static final long TASK = 910104;
    private static final ObjectKey TARGET = new ObjectKey(TargetType.RD_TASK, TASK);
    private static final UploadPurpose PURPOSE = UploadPurpose.RD_TASK_ATTACHMENT;

    @TempDir
    static Path work;

    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;
    @Autowired TransactionTemplate transaction;
    @Autowired FileBindingService bindings;
    @Autowired FileSettings settings;
    @Autowired FileCleanupService cleanup;
    @Autowired NumberSequenceService numbers;
    @LocalServerPort int port;

    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeAll
    void prepareObjects() {
        assertThat(jdbc.sql("SELECT DATABASE()").query(String.class).single()).isEqualTo("prdmanage_s2");
        for (var actor : List.of(ADMIN, OTHER)) {
            jdbc.sql("""
                    INSERT IGNORE INTO t_user
                    (id, user_no, display_name, department_id, status, is_system_admin, create_time, update_time)
                    SELECT :id, :no, :name, id, 'ACTIVE', :admin, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
                    FROM t_department WHERE dept_no = 'ROOT'
                    """).param("id", actor.id()).param("no", actor.userNo()).param("name", actor.displayName())
                    .param("admin", actor.systemAdmin()).update();
        }
        jdbc.sql("""
                INSERT IGNORE INTO t_rd_project
                (id, project_no, name, project_type, development_type, project_size, status, create_time, update_time)
                VALUES (:id, 'S2-PROJECT', 'S2 项目', 'SOFTWARE', 'ITERATION', 'SMALL',
                        'IN_PROGRESS', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))
                """).param("id", PROJECT).update();
        jdbc.sql("""
                INSERT IGNORE INTO t_rd_task
                (id, project_id, task_no, name, status, create_time, update_time)
                VALUES (:id, :project, 'S2-TASK', 'S2 任务', 'IN_PROGRESS', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))
                """).param("id", TASK).param("project", PROJECT).update();
    }

    @Test
    void supportsExactMultipartLimitAndRejectsOneAdditionalByte() throws Exception {
        Path legal = TestPng.withSize(work.resolve("50m.png"), 52_428_800);
        Path large = TestPng.withSize(work.resolve("50m-plus.png"), 52_428_801);
        var accepted = upload(ADMIN, legal, PURPOSE);
        assertThat(accepted.statusCode()).isEqualTo(200);
        assertThat(data(accepted).path("sizeBytes").asText()).isEqualTo("52428800");
        var rejected = upload(ADMIN, large, PURPOSE);
        assertThat(rejected.statusCode()).isEqualTo(413);
        assertThat(data(rejected).path("errorCode").asText()).isEqualTo("PAYLOAD_TOO_LARGE");
    }

    @Test
    void rejectsMalformedFileIds() throws Exception {
        var invalid = request(ADMIN, "/api/files/9223372036854775808/preview", false);
        assertThat(invalid.statusCode()).isEqualTo(422);
        assertThat(data(invalid).path("errorCode").asText()).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void enforcesTemporaryOwnerBindingAndBoundContentAccess() throws Exception {
        Path attachment = TestPng.withSize(work.resolve("附件.png"), 512);
        long id = fileId(upload(ADMIN, attachment, PURPOSE));
        var preview = request(ADMIN, "/api/files/" + id + "/preview", false);
        assertThat(preview.statusCode()).isEqualTo(200);
        assertThat(preview.headers().firstValue("Content-Type")).contains("image/png");
        assertThat(preview.headers().firstValue("Content-Security-Policy")).contains("sandbox; default-src 'none'");
        assertThat(request(OTHER, "/api/files/" + id + "/preview", false).statusCode()).isEqualTo(404);
        assertThat(request(ADMIN, "/api/files/" + id + "/content", false).statusCode()).isEqualTo(404);
        assertThatThrownBy(() -> replace(OTHER, List.of(id))).isInstanceOfSatisfying(ApiException.class, failure ->
                assertThat(failure.errorCode()).isEqualTo("INVALID_FILE_BINDING"));
        replace(ADMIN, List.of(id));
        var download = request(OTHER, "/api/files/" + id + "/content", false);
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(download.headers().firstValue("Content-Type")).contains("application/octet-stream");
        assertThat(download.body()).isEqualTo(Files.readAllBytes(attachment));
        assertThat(download.headers().firstValue("Content-Disposition")).hasValueSatisfying(
                value -> assertThat(value).startsWith("attachment"));
        replace(ADMIN, List.of());
        assertThat(request(ADMIN, "/api/files/" + id + "/content", false).statusCode()).isEqualTo(404);
        assertThat(request(ADMIN, "/api/files/" + id + "/preview", false).statusCode()).isEqualTo(404);
    }

    @Test
    void allowsDownloadsButDeniesUnsafeInlineTypes() throws Exception {
        Path svg = Files.writeString(work.resolve("sample.svg"), "<svg xmlns=\"http://www.w3.org/2000/svg\"/>");
        Path html = Files.writeString(work.resolve("sample.html"), "<!DOCTYPE html><html><body>研发</body></html>");
        for (Path file : List.of(svg, html)) {
            long id = fileId(upload(ADMIN, file, PURPOSE));
            var preview = request(ADMIN, "/api/files/" + id + "/preview", false);
            assertThat(preview.statusCode()).isEqualTo(422);
            assertThat(data(preview).path("errorCode").asText()).isEqualTo("PREVIEW_UNSUPPORTED");
            replace(ADMIN, List.of(id));
            assertThat(request(OTHER, "/api/files/" + id + "/content", false).statusCode()).isEqualTo(200);
            replace(ADMIN, List.of());
            assertThat(upload(ADMIN, file, UploadPurpose.ISSUE_PROBLEM_IMAGE).statusCode()).isEqualTo(422);
        }
    }

    @Test
    void retriesFailedDeletionAndCountsEachCleanupOnlyOnce() throws Exception {
        Path attachment = TestPng.withSize(work.resolve("cleanup.png"), 512);
        long id = fileId(upload(ADMIN, attachment, PURPOSE));
        expire(id);
        assertThat(request(OTHER, "/api/files/cleanup", true).statusCode()).isEqualTo(403);
        String key = jdbc.sql("SELECT CONVERT(storage_key USING ascii) FROM t_file WHERE id = :id")
                .param("id", id).query(String.class).single();
        Path object = settings.root.resolve(key);
        if (settings.root.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            assertThat(Files.getPosixFilePermissions(object)).isEqualTo(PosixFilePermissions.fromString("rw-------"));
        }
        Files.delete(object);
        Files.createDirectory(object);
        Path obstacle = Files.writeString(object.resolve("test"), "prevent deletion");
        var failure = data(request(ADMIN, "/api/files/cleanup", true));
        assertThat(failure.path("failedCount").asInt()).isEqualTo(1);
        assertThat(state(id)).isEqualTo("PURGING");
        Files.delete(obstacle);
        expire(id);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var direct = pool.submit(() -> data(request(ADMIN, "/api/files/cleanup", true)));
            var scheduled = pool.submit(() -> cleanup.clean());
            int manualCount = direct.get(10, TimeUnit.SECONDS).path("cleanedCount").asInt();
            assertThat(manualCount + scheduled.get(10, TimeUnit.SECONDS).cleanedCount()).isEqualTo(1);
        }
        assertThat(state(id)).isEqualTo("PURGED");
        assertThat(Files.exists(object)).isFalse();
        assertThat(cleanup.clean().cleanedCount()).isZero();
    }

    @Test
    void sequenceAllocationsAreUniqueAndSurviveBusinessRollback() throws Exception {
        String allocated = numbers.next(SequenceKey.RD_TASK_PACKAGE);
        transaction.executeWithoutResult(status -> {
            jdbc.sql("UPDATE t_rd_task SET name = :name WHERE id = :id")
                    .param("name", allocated).param("id", TASK).update();
            status.setRollbackOnly();
        });
        assertThat(jdbc.sql("SELECT name FROM t_rd_task WHERE id = :id").param("id", TASK)
                .query(String.class).single()).isEqualTo("S2 任务");
        String next = numbers.next(SequenceKey.RD_TASK_PACKAGE);
        assertThat(numeric(next)).isEqualTo(numeric(allocated) + 1);
        List<Callable<String>> requests = new ArrayList<>();
        for (int index = 0; index < 24; index++) {
            requests.add(() -> numbers.next(SequenceKey.RD_TASK_PACKAGE));
        }
        try (var pool = Executors.newFixedThreadPool(6)) {
            var returned = pool.invokeAll(requests);
            Set<String> distinct = new java.util.HashSet<>();
            for (var entry : returned) distinct.add(entry.get(5, TimeUnit.SECONDS));
            assertThat(distinct).hasSize(24);
        }
    }

    private void replace(CurrentUser actor, List<Long> ids) {
        transaction.executeWithoutResult(status -> {
            jdbc.sql("SELECT id FROM t_rd_task WHERE id = :id FOR UPDATE")
                    .param("id", TASK).query(Long.class).single();
            bindings.replace(actor, TARGET, Map.of(PURPOSE, ids));
        });
    }

    private void expire(long id) {
        jdbc.sql("UPDATE t_file SET expires_at = UTC_TIMESTAMP(3) - INTERVAL 5 SECOND WHERE id = :id")
                .param("id", id).update();
    }

    private String state(long id) {
        return jdbc.sql("SELECT state FROM t_file WHERE id = :id").param("id", id).query(String.class).single();
    }

    private static long numeric(String no) {
        return Long.parseLong(no.substring(no.lastIndexOf('-') + 1));
    }

    private long fileId(HttpResponse<byte[]> response) throws IOException {
        assertThat(response.statusCode()).isEqualTo(200);
        return Long.parseLong(data(response).path("fileId").asText());
    }

    private JsonNode data(HttpResponse<byte[]> response) throws IOException {
        return json.readTree(response.body()).path("data");
    }

    private HttpResponse<byte[]> request(CurrentUser actor, String path, boolean post) throws Exception {
        HttpRequest.Builder request = base(actor, path);
        if (post) request.POST(HttpRequest.BodyPublishers.noBody());
        return client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpResponse<byte[]> upload(CurrentUser actor, Path path, UploadPurpose purpose) throws Exception {
        String boundary = "prdmanage-boundary-22a91";
        String preamble = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"uploadPurpose\"\r\n\r\n"
                + purpose.name() + "\r\n--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"" + path.getFileName() + "\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n";
        var body = HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString(preamble),
                HttpRequest.BodyPublishers.ofFile(path), HttpRequest.BodyPublishers.ofString("\r\n--" + boundary + "--\r\n"));
        return client.send(base(actor, "/api/files/uploads").header("Content-Type",
                "multipart/form-data; boundary=" + boundary).POST(body).build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpRequest.Builder base(CurrentUser actor, String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("X-Test-Actor", actor.userNo()).timeout(java.time.Duration.ofSeconds(15));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Fixtures {

        @Bean
        @Order(0)
        SecurityFilterChain fileTestChain(HttpSecurity http) throws Exception {
            return http.securityMatcher("/api/files/**").csrf(AbstractHttpConfigurer::disable)
                    .addFilterBefore(new TestActorFilter(), AnonymousAuthenticationFilter.class)
                    .authorizeHttpRequests(routes -> routes.anyRequest().authenticated()).build();
        }

        @Bean
        @ConditionalOnMissingBean(ObjectAccessAdapter.class)
        ObjectAccessAdapter testTaskAdapter(JdbcClient jdbc) {
            return new ObjectAccessAdapter() {
                @Override
                public TargetType targetType() {
                    return TargetType.RD_TASK;
                }

                @Override
                public Optional<Target> find(long id, Lock lock) {
                    return jdbc.sql("SELECT name FROM t_rd_task WHERE id = :id")
                            .param("id", id).query((row, count) ->
                                    new Target(row.getString("name"), false)).optional();
                }
            };
        }
    }

    private static class TestActorFilter extends OncePerRequestFilter {

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            String userNo = request.getHeader("X-Test-Actor");
            if (ADMIN.userNo().equals(userNo) || OTHER.userNo().equals(userNo)) {
                CurrentUser actor = ADMIN.userNo().equals(userNo) ? ADMIN : OTHER;
                SecurityContextHolder.getContext().setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(actor, "", List.of()));
            }
            chain.doFilter(request, response);
        }
    }
}
