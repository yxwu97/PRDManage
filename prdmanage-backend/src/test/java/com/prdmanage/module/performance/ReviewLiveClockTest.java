package com.prdmanage.module.performance;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.MutableBusinessClock;
import com.prdmanage.module.performance.review.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.*;
import static org.junit.jupiter.api.Assertions.*;

/** One run per freshly seeded copy. The test clock changes business dates only, never elapsed time. */
@DirtiesContext
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT, properties={
    "server.address=127.0.0.1","server.port=28037","prdmanage.review.valid-tasks-from=2026-11",
    // The isolated clock jumps over 39 hours without expiring the one browser session.
    "prdmanage.auth.session-ttl=48h","PRD_OA_SCHEDULER_ENABLED=false","PRD_REVIEW_REFRESH_ENABLED=false",
    "prdmanage.review.grants=991000:CALCULATE,991000:EVENT,991000:RATING,991000:FEEDBACK,991000:APPROVAL,991000:FREEZE,991001:SELF_CONFIRMATION"})
@EnabledIfEnvironmentVariable(named="PRD_LIVE_CLOCK_IT",matches="true")
@Import(ReviewLiveClockTest.Config.class)
class ReviewLiveClockTest {
    static final String FIRST=System.getenv("PRD_LIVE_FIRST");
    static final MutableBusinessClock CLOCK=new MutableBusinessClock(Instant.parse("2026-12-30T01:00:00Z"));
    @DynamicPropertySource static void isolate(DynamicPropertyRegistry registry) {
        assertEquals("prdmanage_review_e2e7",System.getenv("PRD_DB_NAME"));
        assertEquals("127.0.0.1",System.getenv("PRD_DB_HOST"));
        assertEquals("23437",System.getenv("PRD_DB_PORT"));
        assertEquals("127.0.0.1",System.getenv("PRD_REDIS_HOST"));
        assertEquals("26437",System.getenv("PRD_REDIS_PORT"));
        assertNull(System.getenv("PRD_JDBC_URL"));
        assertNotNull(System.getenv("PRD_DEMO_CRED"));
        assertTrue(Set.of("reviews","adjustments").contains(FIRST));
    }

    static class Trace {
        volatile long start,committed,discarded;
        final AtomicLong caughtUp=new AtomicLong();
        final CountDownLatch loaded=new CountDownLatch(1),resume=new CountDownLatch(1);
        final AtomicBoolean pause=new AtomicBoolean();
    }

    @TestConfiguration static class Config {
        @Bean @Primary BusinessClock testClock() { return CLOCK.businessClock(); }
        @Bean Trace trace() { return new Trace(); }

        @Bean @Primary ReviewPublicationMapper instrumented(JdbcClient client,Trace trace) {
            return new ReviewPublicationMapper(client) {
                @Override public void lockSources() {
                    boolean paused=trace.pause.getAndSet(false);
                    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                        @Override public void afterCommit() { trace.committed=System.nanoTime(); }
                        @Override public void afterCompletion(int status) {
                            if(paused && status==STATUS_ROLLED_BACK) trace.discarded=System.nanoTime();
                        }
                    });
                    if (paused) {
                        trace.loaded.countDown();
                        try {
                            if (!trace.resume.await(20,TimeUnit.SECONDS)) throw new IllegalStateException("missing source update");
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(e);
                        }
                    }
                    super.lockSources();
                }
                @Override public List<Map<String,Object>> batches(LocalDate cutoff) {
                    if(trace.discarded>0) trace.caughtUp.compareAndSet(0,System.nanoTime());
                    return super.batches(cutoff);
                }
            };
        }
    }

    @Autowired Trace trace;
    @Autowired JdbcTemplate db;
    @Autowired JdbcClient client;
    @Autowired PlatformTransactionManager manager;
    @Autowired ReviewRefreshJob job;
    @Autowired ReviewRefreshService refresh;
    @Autowired ReviewRefreshMapper state;
    private final LocalDate month=LocalDate.of(2026,12,1);

    @Test void measuredLiveReviews() throws Exception {
        assertEquals("prdmanage_review_e2e7",db.queryForObject("SELECT DATABASE()",String.class));
        assertEquals(23437,db.queryForObject("SELECT @@port",Integer.class));
        assertEquals(0,count("SELECT COUNT(*) FROM t_review_period WHERE month>='2026-12-01'"));
        assertEquals(170,count("SELECT COUNT(*) FROM t_review_observation WHERE run_id=994201"));
        Path root=Path.of(System.getProperty("live.test.root","..")).toRealPath();
        var builder=new ProcessBuilder("node",root.resolve("specs/004-automate-oa-performance/e2e/live-review.cjs").toString())
            .directory(root.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT);
        builder.environment().keySet().removeIf(k->k.startsWith("PRD_") || k.equals("MYSQL_PWD"));
        for (var key:List.of("PRD_DEMO_CRED","PRD_LIVE_FIRST","PRD_LIVE_CLOCK_IT"))
            builder.environment().put(key,System.getenv(key));
        var process=builder.start();
        try (var reader=process.inputReader(StandardCharsets.UTF_8);
             var writer=process.outputWriter(StandardCharsets.UTF_8);
             var ticks=Executors.newSingleThreadScheduledExecutor()) {
            try {
                drive(reader,writer,ticks);
                assertTrue(process.waitFor(20,TimeUnit.SECONDS));
                assertEquals(0,process.exitValue());
            } finally {
                trace.resume.countDown();
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                if (process.isAlive()) process.destroyForcibly().waitFor();
            }
        }
        // A late replay of the old business date must not overwrite the signed result.
        job.close();
        verifyFailures();
    }

    private void drive(BufferedReader reader,BufferedWriter out,ScheduledExecutorService ticks) throws Exception {
        while(true) {
            String line=CompletableFuture.supplyAsync(()->{
                try { return reader.readLine(); }
                catch (IOException error) { throw new UncheckedIOException(error); }
            }).get(100,TimeUnit.SECONDS);
            assertNotNull(line,"browser exited before PASSED");
            switch(line) {
                case "FIRST" -> {
                    trace.start=System.nanoTime();
                    ticks.scheduleAtFixedRate(job::tick,10,10,TimeUnit.SECONDS);
                }
                case "ADJUST" -> trace.start=System.nanoTime();
                case "OA" -> importBatch(994203,"2026-12-02");
                case "OA_BASE" -> importBatch(994206,"2026-12-01");
                case "OA_GROW" -> importBatch(994207,"2026-11-30");
                case "OA_ZERO" -> importBatch(994208,"2026-12-03");
                case "RD" -> correctDate();
                case "DAY" -> {
                    trace.start=System.nanoTime();
                    CLOCK.set(Instant.parse("2026-12-31T15:59:59Z"));
                }
                case "YEAR" -> CLOCK.set(Instant.parse("2026-12-31T16:00:01Z"));
                case "PASSED" -> { return; }
                default -> {
                    if(!line.matches("VISIBLE (FIRST|ADJUST|OA|RD|DAY) [0-9]+")) fail("unknown browser command");
                    report(line);
                }
            }
            out.write("OK\n");
            out.flush();
        }
    }

    private void report(String line) {
        long seen=System.nanoTime();
        var published=state.find(month);
        assertEquals(Long.valueOf(line.split(" ")[2]),published.publishedRevision());
        assertTrue(trace.committed>=trace.start && trace.committed<=seen);
        System.out.printf("SC002 %s %s commit=%dms visible=%dms%n",FIRST,line,millis(trace.committed),millis(seen));
        assertTrue(millis(seen)<=60000);
        if (line.startsWith("VISIBLE RD") && FIRST.equals("adjustments")) {
            assertTrue(trace.discarded>=trace.start && trace.caughtUp.get()>=trace.discarded);
            System.out.printf("SC002 RD rollback=%dms next-input=%dms%n",millis(trace.discarded),millis(trace.caughtUp.get()));
        }
    }

    private long millis(long t) { return TimeUnit.NANOSECONDS.toMillis(t-trace.start); }

    private void importBatch(int id,String due) {
        new TransactionTemplate(manager).executeWithoutResult(tx->{
            ReviewSourceLock.lock(client);
            db.update("""
                INSERT INTO t_presales_oa_sync_run(id,started_by,config_snapshot,status,stage,started_at,finished_at,total_count,workflow_type)
                VALUES(?,991000,'{}','SUCCEEDED','DONE','2026-12-23','2026-12-23 00:30:00',1,'SER01')
                """,id);
            assertEquals(1,db.update("""
                INSERT INTO t_review_oa_fact(workflow_type,danh,source_id,run_id,observed_at,node_name,plan_on,
                    completed_at,completion_field,digest,quality,owner_ids,source_title)
                SELECT workflow_type,danh,source_id,?,'2026-12-23 00:30:00',node_name,?,completed_at,completion_field,?,
                    quality,owner_ids,source_title FROM t_review_oa_fact WHERE run_id=994201 AND danh='LIVE-001'
                """,id,due,"live-"+id));
            db.update("INSERT INTO t_review_observation SELECT workflow_type,run_id,danh,id FROM t_review_oa_fact WHERE run_id=?",id);
            trace.start=System.nanoTime();
        });
    }

    private void correctDate() throws InterruptedException {
        if (FIRST.equals("adjustments")) {
            trace.pause.set(true);
            db.update("UPDATE t_rd_task SET version=version+1 WHERE id=994202");
            assertTrue(trace.loaded.await(40,TimeUnit.SECONDS));
        }
        try {
            new TransactionTemplate(manager).executeWithoutResult(tx->{
                ReviewSourceLock.lock(client);
                assertEquals(1,db.update("""
                    UPDATE t_rd_task SET version=version+1,actual_end_date='2026-12-02' WHERE id=994202
                    """));
                trace.start=System.nanoTime();
            });
        } finally {
            trace.resume.countDown();
        }
    }

    private int count(String sql) { return db.queryForObject(sql,Integer.class); }

    private void verifyFailures() {
        CLOCK.set(Instant.parse("2026-12-31T15:59:59Z"));
        long published=state.find(month).publishedRevision();
        assertEquals(1,count("SELECT COUNT(*) FROM t_review_sheet WHERE approval IS NOT NULL AND month='2026-12-01'"));
        importBatch(994209,"2026-11-30");
        refresh.check();
        assertEquals("BLOCKED",state.find(month).state());
        refresh.check();
        assertEquals("BLOCKED",state.find(month).state());
        assertEquals(published,state.find(month).publishedRevision());
        assertEquals(1,count("SELECT COUNT(*) FROM t_review_refresh_log WHERE outcome='BLOCKED' AND month='2026-12-01'"));
        assertEquals(0,count("SELECT COUNT(*) FROM t_review_sheet WHERE month='2026-12-01' AND revision>"+published));
        System.out.println("SC003 signed result preserved and repeated block deduplicated");
    }
}
