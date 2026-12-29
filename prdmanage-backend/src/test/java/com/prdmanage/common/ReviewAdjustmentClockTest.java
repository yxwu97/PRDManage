package com.prdmanage.common;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import static org.junit.jupiter.api.Assertions.*;

@DirtiesContext
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,
    properties={"server.address=127.0.0.1","server.port=28037","prdmanage.review.valid-tasks-from=2026-11",
        "prdmanage.review.grants=991000:CALCULATE,991000:EVENT,991000:RATING,991000:FEEDBACK,991000:APPROVAL,991000:FREEZE,991001:SELF_CONFIRMATION"})
@EnabledIfEnvironmentVariable(named="PRD_ADJUSTMENT_CLOCK_IT",matches="true")
@Import(ReviewAdjustmentClockTest.Config.class)
class ReviewAdjustmentClockTest {
    private static final MutableBusinessClock CLOCK=new MutableBusinessClock(Instant.parse("2026-12-31T15:59:59Z"));

    @DynamicPropertySource static void isolation(DynamicPropertyRegistry registry) {
        assertEquals("prdmanage_review_e2e7",System.getenv("PRD_DB_NAME"));
        assertEquals("127.0.0.1",System.getenv("PRD_DB_HOST"));
        assertEquals("23437",System.getenv("PRD_DB_PORT"));
        assertEquals("127.0.0.1",System.getenv("PRD_REDIS_HOST"));
        assertEquals("26437",System.getenv("PRD_REDIS_PORT"));
        assertNull(System.getenv("PRD_JDBC_URL"));
        assertNotNull(System.getenv("PRD_DEMO_CRED"));
    }

    @TestConfiguration
    static class Config {
        @Bean @Primary BusinessClock testClock() {
            return CLOCK.businessClock();
        }
    }

    @Test void resetAfterShanghaiNewYear(
            @org.springframework.beans.factory.annotation.Autowired com.prdmanage.module.performance.review.MonthlyReviewService monthly,
            @org.springframework.beans.factory.annotation.Autowired org.springframework.jdbc.core.JdbcTemplate db) throws Exception {
        assertEquals("prdmanage_review_e2e7",db.queryForObject("SELECT DATABASE()",String.class));
        assertEquals(23437,db.queryForObject("SELECT @@port",Integer.class));
        if (db.queryForObject("SELECT count(*) FROM t_review_period WHERE month='2026-11-01'",Integer.class)==0)
            monthly.calculate(new CurrentUser(991000,"e2eadmin","验收管理员",true),LocalDate.of(2026,11,1),
                java.util.Map.of("requestId","clock-fixture"));
        Path root=Path.of("..").toRealPath();
        Path script=root.resolve("specs/003-unify-performance-adjustments/e2e/adjustments-list.cjs");
        var builder=new ProcessBuilder("node",script.toString()).directory(root.toFile())
            .redirectError(ProcessBuilder.Redirect.INHERIT);
        builder.environment().keySet().removeIf(k->k.startsWith("PRD_") || k.equals("MYSQL_PWD"));
        builder.environment().put("PRD_DEMO_CRED",System.getenv("PRD_DEMO_CRED"));
        builder.environment().put("PRD_ADJUSTMENT_CLOCK_IT","true");
        var process=builder.start();
        try (var reader=process.inputReader(StandardCharsets.UTF_8);
             var writer=process.outputWriter(StandardCharsets.UTF_8)) {
            try {
                assertEquals("READY_FOR_2027",line(reader));
                CLOCK.set(Instant.parse("2026-12-31T16:00:01Z"));
                writer.write("ADVANCE_DONE\n");
                writer.flush();
                assertEquals("PASSED",line(reader));
                assertTrue(process.waitFor(20,TimeUnit.SECONDS));
                assertEquals(0,process.exitValue());
            } finally {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                if (process.isAlive()) process.destroyForcibly().waitFor();
            }
        }
    }

    private String line(BufferedReader reader) throws Exception {
        return CompletableFuture.supplyAsync(()->{
            try { return reader.readLine(); }
            catch (IOException ex) { throw new UncheckedIOException(ex); }
        }).get(90,TimeUnit.SECONDS);
    }
}
