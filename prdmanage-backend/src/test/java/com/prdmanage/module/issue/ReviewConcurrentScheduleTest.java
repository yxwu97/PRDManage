package com.prdmanage.module.issue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.*;
import com.prdmanage.module.performance.review.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.awaitility.Awaitility.await;

@DirtiesContext
@SpringBootTest(properties={"prdmanage.review.valid-tasks-from=2026-11",
    "PRD_OA_SCHEDULER_ENABLED=false","PRD_REVIEW_REFRESH_ENABLED=false"})
@EnabledIfEnvironmentVariable(named="PRD_LIVE_RACE_IT",matches="true")
@Import(ReviewConcurrentScheduleTest.Config.class)
class ReviewConcurrentScheduleTest {
    static final MutableBusinessClock CLOCK=new MutableBusinessClock(Instant.parse("2026-12-31T15:58:00Z"));
    static final CountDownLatch REQUEST=new CountDownLatch(1),REPLY=new CountDownLatch(1);
    static final AtomicInteger calls=new AtomicInteger();
    static final CurrentUser ADMIN=new CurrentUser(991000,"e2eadmin","验收管理员",true);
    static final CurrentUser LEAD=new CurrentUser(993002,"adjust2","同名组长",false);
    static final LocalDate DEC=LocalDate.of(2026,12,1);
    static HttpServer server;
    static String url;
    @TestConfiguration static class Config {
        @Bean @Primary BusinessClock testClock() { return CLOCK.businessClock(); }
    }

    @DynamicPropertySource static void isolate(DynamicPropertyRegistry registry) throws Exception {
        assertEquals("prdmanage_review_e2e7",System.getenv("PRD_DB_NAME"));
        assertEquals("127.0.0.1",System.getenv("PRD_DB_HOST"));
        assertEquals("23437",System.getenv("PRD_DB_PORT"));
        assertEquals("127.0.0.1",System.getenv("PRD_REDIS_HOST"));
        assertEquals("26437",System.getenv("PRD_REDIS_PORT"));
        assertNull(System.getenv("PRD_JDBC_URL"));
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        String path="/TuShu/getWorkflowInfo";
        server.createContext(path,exchange->{
            try (exchange) {
                var body=new ObjectMapper().readTree(exchange.getRequestBody());
                if (!"BSCM04".equals(body.path("wftype").asText())) return;
                calls.incrementAndGet();
                REQUEST.countDown();
                try { if (!REPLY.await(50,TimeUnit.SECONDS)) return; }
                catch(InterruptedException error) { Thread.currentThread().interrupt(); return; }
                var bytes="{\"code\":\"0\",\"data\":[]}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200,bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        url="http://127.0.0.1:"+server.getAddress().getPort()+path;
        registry.add("prdmanage.oa-sync.allowed-urls",()->url);
    }

    @AfterAll static void stop() {
        REPLY.countDown();
        if(server!=null) server.stop(0);
    }

    @Autowired OaScheduleService service;
    @Autowired OaScheduleCoordinator oa;
    @Autowired ReviewAdjustmentService edits;
    @Autowired ReviewRefreshJob refresh;
    @Autowired ReviewPeriodMapper periods;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired JdbcClient client;
    @Autowired PlatformTransactionManager manager;

    private int count(String query) { return db.queryForObject(query,Integer.class); }
    private long elapsed(long start) { return TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start); }

    private void waitFor(LocalDate month,long revision) {
        await().atMost(25,TimeUnit.SECONDS).until(()->periods.find(month).map(p->p.revision()==revision).orElse(false));
        assertEquals(169,db.queryForObject("SELECT COUNT(*) FROM t_review_sheet WHERE month=? AND revision=?",
            Integer.class,month,revision));
    }

    private int save(CurrentUser actor,long user,String version,CyclicBarrier both) throws Exception {
        var data=json.createObjectNode().put("userId",Long.toString(user)).put("requestId",UUID.randomUUID().toString())
            .put("revision","1").put("version","0").put("periodVersion",version).put("indicator","MANAGEMENT")
            .put("operation","ADD").put("description","跨年并发登记");
        data.putObject("event").put("kind","VIOLATION").put("quantity",1).put("provider","研发中心")
            .put("evidenceRef","LIVE-RACE");
        both.await(5,TimeUnit.SECONDS);
        try { edits.change(actor,DEC,data); return 200; }
        catch (ApiException error) {
            System.out.println("T076 adjustment refused "+error.errorCode());
            return error.status().value();
        }
    }

    private void race() throws Exception {
        var version=Long.toString(periods.find(DEC).orElseThrow().version());
        var both=new CyclicBarrier(2);
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var a=pool.submit(()->save(ADMIN,991001,version,both));
            var b=pool.submit(()->save(LEAD,991002,version,both));
            assertEquals(Set.of(200,409),Set.of(a.get(25,TimeUnit.SECONDS),b.get(25,TimeUnit.SECONDS)));
        }
        waitFor(DEC,2);
        assertEquals(1,count("SELECT COUNT(*) FROM t_review_adjustment_change WHERE month='2026-12-01'"));
    }

    private void prepare() {
        assertEquals("prdmanage_review_e2e7",db.queryForObject("SELECT DATABASE()",String.class));
        assertEquals(23437,count("SELECT @@port"));
        assertEquals(170,count("SELECT COUNT(*) FROM t_review_observation WHERE run_id=994201"));
        assertEquals(0,count("SELECT COUNT(*) FROM t_review_period WHERE month>='2026-12-01'"));
        db.update("UPDATE t_presales_oa_sync_config SET enabled=0");
        db.update("UPDATE t_oa_sync_config SET enabled=1,start_date='2026-12-01',endpoint_url=?,timeout_seconds=60 WHERE id=1",url);
        service.save(ADMIN,json.createObjectNode().put("dailyTime","23:59").put("enabled",true)
            .put("version",Long.toString(service.get().version())));
    }

    @Test void blockedOaAndConcurrentEditsAcrossShanghaiNewYear() throws Exception {
        prepare();
        CLOCK.set(Instant.parse("2026-12-31T15:59:00Z"));
        oa.tick();
        assertTrue(REQUEST.await(8,TimeUnit.SECONDS));
        long start=System.nanoTime();
        oa.tick();
        refresh.tick();
        waitFor(DEC,1);
        System.out.println("T076 December revision=1 ms="+elapsed(start));
        race();
        System.out.println("T076 writers=200/409 ms="+elapsed(start));
        new TransactionTemplate(manager).executeWithoutResult(tx->{
            ReviewSourceLock.rd(client,994202);
            assertEquals(1,db.update("UPDATE t_rd_task SET version=version+1,actual_end_date='2026-12-02' WHERE id=994202"));
        });
        refresh.tick();
        waitFor(DEC,3);
        assertEquals(100,count("SELECT total FROM t_review_sheet WHERE month='2026-12-01' AND revision=3 AND user_id=991002"));
        System.out.println("T076 December revision=3 ms="+elapsed(start));
        CLOCK.set(Instant.parse("2026-12-31T16:00:01Z"));
        refresh.tick();
        waitFor(DEC.plusMonths(1),1);
        assertEquals(1,count("SELECT COUNT(*) FROM t_oa_schedule_item WHERE state='RUNNING' AND workflow_type='BSCM04'"));
        System.out.println("T076 January revision=1 delayed OA ms="+elapsed(start));
        REPLY.countDown();
        await().atMost(12,TimeUnit.SECONDS).until(()->count("SELECT COUNT(*) FROM t_oa_schedule_item WHERE state='SUCCEEDED' AND workflow_type='BSCM04'")==1);
        oa.tick();
        assertEquals(1,calls.get());
        assertEquals(1,count("SELECT COUNT(*) FROM t_oa_schedule_round WHERE business_date='2026-12-31'"));
        assertEquals(5,count("SELECT COUNT(*) FROM t_oa_schedule_item"));
        assertEquals(3,periods.find(DEC).orElseThrow().revision());
        assertEquals(169*4,count("SELECT COUNT(*) FROM t_review_sheet WHERE month>='2026-12-01'"));
        assertTrue(elapsed(start)<60000);
        System.out.println("T076 OA finished once ms="+elapsed(start));
    }
}
