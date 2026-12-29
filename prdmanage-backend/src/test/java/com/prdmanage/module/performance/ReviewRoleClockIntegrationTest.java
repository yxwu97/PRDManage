package com.prdmanage.module.performance;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.MutableBusinessClock;
import com.prdmanage.module.performance.review.*;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.*;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import static org.junit.jupiter.api.Assertions.*;

/** Disposable 005 browser fixture only. Each case starts a fresh normal Web scheduler. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={
    "server.address=127.0.0.1","server.port=28037","prdmanage.review.valid-tasks-from=2026-11",
    "PRD_OA_SCHEDULER_ENABLED=false","PRD_REVIEW_REFRESH_ENABLED=true","prdmanage.normal-web=true",
    "prdmanage.review.grants=","prdmanage.auth.session-ttl=48h"})
@EnabledIfEnvironmentVariable(named="PRD_ROLE_CLOCK_IT",matches="true")
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@Import(ReviewRoleClockIntegrationTest.Config.class)
class ReviewRoleClockIntegrationTest {
    private static final String SCHEMA="prdmanage_review_e2e7";
    private static final Instant NOV=Instant.parse("2026-11-30T15:59:59Z");
    private static final Instant DEC=Instant.parse("2026-11-30T16:00:00Z");
    private static final Path ROOT=Path.of(System.getProperty("live.test.root","..")).toAbsolutePath().normalize();
    private static final Path CSV=ROOT.resolve(".local/plan004/005/timing.csv");

    @DynamicPropertySource static void isolation(DynamicPropertyRegistry registry) {
        String prefix=System.getenv("PRD_REDIS_PREFIX")+"clock-"+UUID.randomUUID()+":";
        registry.add("prdmanage.redis-prefix",()->prefix);
        assertEquals(SCHEMA,System.getenv("PRD_DB_NAME"));
        assertEquals("127.0.0.1",System.getenv("PRD_DB_HOST"));
        assertEquals("127.0.0.1",System.getenv("PRD_REDIS_HOST"));
        assertEquals("23437",System.getenv("PRD_DB_PORT"));
        assertEquals("26437",System.getenv("PRD_REDIS_PORT"));
        assertTrue(System.getenv("PRD_REDIS_PREFIX").contains("005"));
        assertNull(System.getenv("PRD_JDBC_URL"));
        assertNotNull(System.getenv("PRD_DEMO_CRED"));
    }

    static final class Trace implements TransactionExecutionListener {
        final MutableBusinessClock clock=new MutableBusinessClock(Instant.parse("2026-10-30T00:00:00Z"));
        final AtomicBoolean pause=new AtomicBoolean();
        final CountDownLatch loaded=new CountDownLatch(1), release=new CountDownLatch(1);
        volatile long start, published;

        @Override public void afterCommit(TransactionExecution tx,Throwable failure) {
            if(failure!=null) return;
            String name=tx.getTransactionName();
            if(name==null) return;
            if(name.endsWith("ReviewRoleService.assign")) {
                published=0;
                start=System.nanoTime();
            } else if(start!=0 && name.endsWith("MonthlyReviewService.publishCurrent")) {
                published=System.nanoTime();
            }
        }
    }

    @TestConfiguration(proxyBeanMethods=false) static class Config {
        @Bean Trace trace(){return new Trace();}
        @Bean @Primary BusinessClock clock005(Trace trace){return trace.clock.businessClock();}
        @Bean @Primary ReviewInputService measuredInputs(ReviewRdTaskMapper rd, ReviewOaFactMapper oa,
                ReviewCoverageReconciler coverage,ReviewPublicationMapper db,ObjectMapper json,Trace trace) {
            return new ReviewInputService(rd,oa,coverage,db,json) {
                @Override public Snapshot load(LocalDate cutoff) {
                    var result=super.load(cutoff);
                    // Pause comparison only, after the claim transaction released the cutover lock.
                    if(!TransactionSynchronizationManager.isActualTransactionActive() &&
                            trace.start!=0 && trace.pause.compareAndSet(true,false)) {
                        trace.loaded.countDown();
                        try { assertTrue(trace.release.await(35,TimeUnit.SECONDS)); }
                        catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}
                    }
                    return result;
                }
            };
        }
    }

    @Autowired Trace trace;
    @Autowired JdbcTemplate db;
    @Autowired ConfigurableTransactionManager tx;
    private int count(String sql) { return db.queryForObject(sql,Integer.class); }

    // Reset only synthetic 005 results. No other application may share this schema.
    private void prepare(String scenario,boolean demotion) {
        assertEquals(SCHEMA,db.queryForObject("SELECT DATABASE()",String.class));
        assertEquals(23437,count("SELECT @@port"));
        assertEquals(170,count("SELECT COUNT(*) FROM t_review_observation WHERE run_id=994201"));
        assertEquals(161,count("SELECT COUNT(*) FROM t_user WHERE id BETWEEN 994001 AND 994161"));
        assertEquals(1,count("SELECT COUNT(*) FROM t_user WHERE id=991000 AND user_no='e2eadmin'"));
        assertEquals(0,count("SELECT COUNT(*) FROM t_review_adjustment_change"));
        assertEquals(0,count("SELECT COUNT(*) FROM t_review_sheet WHERE self_confirmation IS NOT NULL OR approval IS NOT NULL"));
        assertEquals(0,count("SELECT COUNT(*) FROM t_review_period WHERE month NOT IN ('2026-11-01','2026-12-01','2027-01-01')"));
        new TransactionTemplate((PlatformTransactionManager)tx).executeWithoutResult(status->{
            for(String table:List.of("task","event","line","sheet","owner","input","member","refresh_log","refresh","period"))
                db.update("DELETE FROM t_review_"+table);
            db.update("DELETE FROM t_review_role_change WHERE actor_id=991000 AND request_id LIKE 'it005-%'");
            db.update("DELETE FROM t_review_assignment WHERE user_id IN (991001,991002,993003,994161) AND effective_month='2026-12-01'");
            // The closed leader case starts with a published lead sheet, before t0.
            if (demotion) db.update("""
                INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
                VALUES (991001,'2026-12-01',-102,2,991000,'2026-11-29')
                """);
            db.update("UPDATE t_review_cutover SET activation_month=? WHERE id=1",
                    scenario.equals("activation")?"2026-12-01":"2026-11-01");
            // Place all 170 valid source lines on the first day of the test month.
            db.update("UPDATE t_presales_oa_sync_run SET started_at='2026-11-30 16:00:00',finished_at='2026-11-30 16:00:00' WHERE id=994201");
            db.update("UPDATE t_review_oa_fact SET observed_at='2026-11-30 16:00:00',completed_at='2026-11-30 16:00:00',plan_on='2026-11-30' WHERE run_id=994201");
        });
        tx.addListener(trace);
        boolean first=scenario.equals("activation")||scenario.equals("new-month");
        trace.clock.set(scenario.equals("boundary") ? Instant.parse("2026-12-31T15:59:59Z") : first?NOV:DEC);
        if(!scenario.equals("activation")) {
            String month=first?"2026-11-01":"2026-12-01";
            await(()->count("SELECT COUNT(*) FROM t_review_period WHERE month='"+month+"' AND revision>0")==1,"baseline");
        }
    }

    private void await(java.util.function.BooleanSupplier condition,String operation) {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(60);
        while(!condition.getAsBoolean()) {
            if(System.nanoTime()>deadline) fail("Timeout: "+operation);
            try {Thread.sleep(50);} catch(InterruptedException e){Thread.currentThread().interrupt();fail(e);}
        }
    }
    static Stream<String> cases() {
        String filter=System.getenv().getOrDefault("PRD_ROLE_CASE",".*");
        if (filter.equals("boundary")) return Stream.of("boundary/closed");
        return Stream.of("activation","new-month","first","transfer","leader","remove","batch","overlap")
                .flatMap(name->Stream.of(name+"/open",name+"/closed")).filter(name->name.matches(filter));
    }

    @ParameterizedTest(name="{0}") @MethodSource("cases")
    void timing(String sample) throws Exception {
        String[] parts=sample.split("/");
        prepare(parts[0],sample.equals("leader/closed"));
        boolean boundary=parts[0].equals("boundary");
        Path scripts=ROOT.resolve("specs/005-apply-monthly-roles/e2e");
        if (boundary) {
            new ResourceDatabasePopulator(new FileSystemResource(scripts.resolve("role-access.sql")))
                    .execute(Objects.requireNonNull(db.getDataSource()));
        }
        var cmd=new ProcessBuilder("node",scripts.resolve(boundary?"role-access.spec.ts":"role-latency.spec.ts").toString(),
                parts[0],parts[1]).directory(ROOT.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT);
        cmd.environment().keySet().removeIf(k->k.startsWith("PRD_")&&!k.equals("PRD_DEMO_CRED")||k.equals("MYSQL_PWD"));
        var child=cmd.start();
        long end=0, published=0;
        boolean confirmed=false;
        try(var in=child.inputReader();var out=child.outputWriter()){
            boolean visible=false;
            for(;;){
                var line=CompletableFuture.supplyAsync(()->{
                    try{return in.readLine();}catch(IOException e){throw new UncheckedIOException(e);}
                }).get(85,TimeUnit.SECONDS);
                assertNotNull(line,"browser stopped: "+sample);
                if(line.equals("DONE"))break;
                switch(line) {
                    case "BEGIN" -> {trace.start=System.nanoTime();trace.clock.set(DEC);}
                    case "ARM" -> trace.pause.set(true);
                    case "YEAR" -> {
                        assertTrue(boundary && trace.loaded.await(30,TimeUnit.SECONDS));
                        trace.clock.set(Instant.parse("2026-12-31T16:00:00Z"));
                        trace.release.countDown();
                        visible=true;
                    }
                    case "PAUSED" -> assertTrue(trace.loaded.await(30,TimeUnit.SECONDS));
                    case "RESUME" -> trace.release.countDown();
                    case "PUBLISHED" -> await(()->trace.published>trace.start && trace.start!=0,"publication");
                    case "VISIBLE" -> {
                        // Capture first visibility now. Subsequent API and process checks cannot extend t2.
                        end=System.nanoTime();
                        published=trace.published;
                        assertFalse(visible);
                        assertTrue(trace.start!=0 && published>=trace.start && end>=published
                            && end-trace.start<=60_000_000_000L,sample);
                        assertEquals(169,count("SELECT COUNT(*) FROM t_review_member WHERE month='2026-12-01' AND in_roster=1"));
                        assertTrue(count("SELECT COUNT(*) FROM t_review_input WHERE month='2026-12-01' AND revision=(SELECT revision FROM t_review_period WHERE month='2026-12-01') AND state='INCLUDED' AND source_type='SER01'")>=170);
                        visible=true;
                    }
                    default -> fail("Unexpected event");
                }
                out.write("OK\n");out.flush();
            }
            assertTrue(visible);
            // End the command pipe explicitly. On Windows an open stdin can keep Node alive.
            out.close();
            assertTrue(child.waitFor(45,TimeUnit.SECONDS), "Browser did not exit after DONE");
            assertEquals(0,child.exitValue());
            confirmed=true;
            if (boundary) {
                assertEquals(1,count("SELECT COUNT(*) FROM t_review_refresh WHERE month='2026-12-01' AND role_seq>applied_role_seq AND published_revision=1"));
                System.out.println("SC004 boundary: December remained pending across January and both duty views passed");
            }
        } finally {
            trace.release.countDown();
            child.descendants().forEach(ProcessHandle::destroyForcibly);
            if(child.isAlive())child.destroyForcibly().waitFor();
            if (!boundary) {
                Files.createDirectories(CSV.getParent());
                if(!Files.exists(CSV)) Files.writeString(CSV,"scenario,mode,t0,t1,t2,valid\n");
                Files.writeString(CSV,String.join(",",parts)+","+trace.start+","+published+","+end+","+confirmed+"\n",StandardOpenOption.APPEND);
                System.out.printf("SC001 %s backend=%dms visible=%dms valid=%s%n",sample,
                    (published-trace.start)/1_000_000,(end-trace.start)/1_000_000,confirmed);
            }
        }
    }
}
