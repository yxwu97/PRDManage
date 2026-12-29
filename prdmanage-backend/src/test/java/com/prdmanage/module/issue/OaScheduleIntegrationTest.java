package com.prdmanage.module.issue;

import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static com.prdmanage.common.BusinessClock.BUSINESS_ZONE;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@EnabledIfEnvironmentVariable(named="PRD_OA_SYNC_IT",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(OaScheduleIntegrationTest.Config.class)
@DirtiesContext
class OaScheduleIntegrationTest {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final Map<String,String> REQUESTS=new ConcurrentHashMap<>();
    private static HttpServer server;
    private static ExecutorService workers;
    private static String url;
    private static volatile String failing;
    private static volatile CountDownLatch hold;
    @Autowired JdbcClient db;
    @Autowired TestClock clock;
    @Autowired ObjectMapper json;
    @Autowired OaScheduleCoordinator job;
    @Autowired OaScheduleService service;
    @Autowired OaSyncRunService issue;
    @Autowired OaScheduleMapper plans;
    @Autowired OaScheduleRoundMapper rounds;
    @Autowired OaScheduleItemMapper items;
    @Autowired List<ScheduledFlowAdapter> flows;
    @Autowired PlatformTransactionManager transactions;

    static class TestClock extends BusinessClock {
        private volatile Instant time=Instant.now();
        @Override public Instant now() { return time; }
        void at(LocalDate day,int minute) {
            time=day.atTime(7,minute).atZone(BUSINESS_ZONE).toInstant();
        }
    }
    @TestConfiguration static class Config {
        @Bean @Primary TestClock scheduleClock() { return new TestClock(); }
    }

    @DynamicPropertySource static void setup(DynamicPropertyRegistry r) throws Exception {
        assertThat(System.getenv("PRD_DB_NAME")).isEqualTo("prdmanage_oa_it");
        assertThat(System.getenv("PRD_JDBC_URL")).isNull();
        assertThat(System.getenv("PRD_DB_HOST")).isEqualTo("127.0.0.1");
        assertThat(System.getenv("PRD_REDIS_HOST")).isEqualTo("127.0.0.1");
        assertThat(System.getenv("PRD_DB_PORT")).matches("[0-9]+").isNotEqualTo("13327");
        assertThat(System.getenv("PRD_REDIS_PORT")).matches("[0-9]+").isNotEqualTo("16327");
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        workers=Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(workers);
        server.createContext("/TuShu/getWorkflowInfo", exchange->{
            try(exchange) {
                var body=JSON.readTree(exchange.getRequestBody());
                String type=body.path("wftype").asText();
                REQUESTS.put(type,body.path("date").asText());
                var gate=hold;
                if ("BSCM04".equals(type) && gate!=null) {
                    try { gate.await(10,TimeUnit.SECONDS); }
                    catch(InterruptedException e){Thread.currentThread().interrupt();}
                }
                byte[] payload=JSON.writeValueAsBytes(Map.of("code",type.equals(failing)?"1":"0","data",List.of()));
                exchange.sendResponseHeaders(200,payload.length);
                exchange.getResponseBody().write(payload);
            }
        });
        server.start();
        url="http://127.0.0.1:"+server.getAddress().getPort()+"/TuShu/getWorkflowInfo";
        r.add("prdmanage.oa-sync.allowed-urls",()->url);
    }
    @AfterAll static void cleanup() {
        if(hold!=null) hold.countDown();
        if(server!=null) server.stop(0);
        if(workers!=null) workers.shutdownNow();
    }

    @Test void scheduleLifecycle() throws Exception {
        assertThat(db.sql("SELECT DATABASE()").query(String.class).single()).isEqualTo("prdmanage_oa_it");
        var start=db.sql("SELECT COALESCE(MAX(business_date),DATE('2026-12-20')) FROM t_oa_schedule_round")
                .query(LocalDate.class).single().plusDays(1);
        clock.at(start,29);
        String no="SC"+UUID.randomUUID().toString().substring(0,10);
        db.sql("""
            INSERT INTO t_user(user_no,display_name,department_id,password_hash,status,is_system_admin,create_time,update_time)
            SELECT ?, '计划样本', id, 'disabled', 'ACTIVE', 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
            FROM t_department WHERE dept_no='ROOT'
            """).param(no).update();
        var admin=db.sql("SELECT id,user_no,display_name,is_system_admin AS system_admin FROM t_user WHERE user_no=?")
                .param(no).query(CurrentUser.class).single();
        Map<String,String> expected=new HashMap<>();
        int n=0;
        for (String type:List.of("COM04","SER01","BSAL05","BSCM04","SER02")) {
            String date=start.minusDays(++n).toString();
            expected.put(type,date);
            String cfg="BSCM04".equals(type)?"t_oa_sync_config":"t_presales_oa_sync_config";
            String where="BSCM04".equals(type)?"id=1":"workflow_type='"+type+"'";
            db.sql("UPDATE "+cfg+" SET enabled=1,start_date=?,endpoint_url=?,version=version+1 WHERE "+where)
                .params(date,url).update();
        }
        if (service.get().latestRound()==null) {
            var empty=json.valueToTree(service.get()).path("lastSuccesses");
            assertThat(empty.size()).isEqualTo(5);
            assertThat(empty.get(3).path("workflowType").textValue()).isEqualTo("BSCM04");
            issue.start(admin,null);
            await().atMost(Duration.ofSeconds(10)).until(()->"SUCCEEDED".equals(issue.latest().status()));
            var manual=json.valueToTree(service.get()).path("lastSuccesses");
            assertThat(manual.get(3).path("lastSuccessAt").asText()).endsWith("Z");
            for (int i:List.of(0,1,2,4)) assertThat(manual.get(i)).isEqualTo(empty.get(i));
            assertThat(service.get().latestRound()).isNull();
            REQUESTS.clear();
        }
        var body=json.createObjectNode().put("dailyTime","07:30").put("enabled",true)
                .put("version",Long.toString(service.get().version()));
        var enabled=service.save(admin,body);
        assertThat(enabled.nextDueAt()).isEqualTo(start.minusDays(1).atTime(23,30));
        assertThatThrownBy(()->service.save(admin,body)).isInstanceOfSatisfying(ApiException.class,
                e->assertThat(e.status().value()).isEqualTo(409));
        assertThatThrownBy(()->service.rounds(0,10)).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->service.detail(Long.MAX_VALUE)).isInstanceOfSatisfying(ApiException.class,
                e->assertThat(e.status().value()).isEqualTo(404));
        job.tick();
        assertThat(REQUESTS).isEmpty();
        clock.at(start,30);
        job.tick();
        job.tick();
        var first=done("SUCCEEDED");
        var wire=json.readTree(json.writeValueAsBytes(first));
        assertThat(wire.path("roundId").isTextual()).isTrue();
        assertThat(wire.path("trigger").textValue()).isEqualTo("SCHEDULED");
        assertThat(wire.path("items").get(0).path("lastSuccessAt").textValue()).endsWith("Z");
        assertThat(REQUESTS).containsExactlyInAnyOrderEntriesOf(expected);
        assertThat(first.items()).hasSize(5).allMatch(i->i.lastSuccessAt()!=null && i.runId()!=null);
        assertThat(json.writeValueAsString(first)).doesNotContain(url,"dispatchSnapshot","configSnapshot");
        assertThat(issue.latest().roundId()).isEqualTo(first.round().roundId());
        var changed=service.save(admin,body.put("dailyTime","07:31").put("version",""+enabled.version()));
        clock.at(start,31);
        job.tick();
        assertThat(service.get().latestRound().roundId()).isEqualTo(first.round().roundId());
        hold=new CountDownLatch(1);
        issue.start(admin,null);
        failing="SER02";
        db.sql("UPDATE t_presales_oa_sync_config SET enabled=0 WHERE workflow_type='COM04'").update();
        clock.at(start.plusDays(1),31);
        try { job.tick(); } finally { hold.countDown(); }
        var second=done("PARTIAL");
        assertThat(second.items()).extracting(OaScheduleTypes.Item::state)
                .containsExactly("SKIPPED","SUCCEEDED","SUCCEEDED","SKIPPED","FAILED");
        assertThat(second.items().get(3).reasonCode()).isEqualTo("BUSY");
        assertThat(second.items().get(4).lastSuccessAt()).isEqualTo(first.items().get(4).lastSuccessAt());
        clock.at(start.plusDays(2),33);
        job.tick();
        done("MISSED");
        db.sql("UPDATE t_user SET is_system_admin=0 WHERE id=?").param(admin.id()).update();
        clock.at(start.plusDays(3),31);
        job.tick();
        assertThat(done("FAILED").items()).allMatch(i->"AUTH_REVOKED".equals(i.reasonCode()));
        db.sql("UPDATE t_user SET is_system_admin=1 WHERE id=?").param(admin.id()).update();
        verifyDispatchIsolation(start.plusDays(4));
        verifyInterruptedRecovery(first);
        verifyTimeoutAndSnapshot(start.plusDays(5),first);
        service.save(admin,body.put("enabled",false).put("version",""+changed.version()));
        assertThat(service.get().nextDueAt()).isNull();
    }

    private void verifyTimeoutAndSnapshot(LocalDate day,OaScheduleTypes.Detail first) throws Exception {
        var date=day.minusDays(1).toString();
        db.sql("UPDATE t_oa_sync_config SET timeout_seconds=5,start_date=?,version=version+1 WHERE id=1")
                .param(date).update();
        REQUESTS.clear();
        failing=null;
        hold=new CountDownLatch(1);
        clock.at(day,31);
        try {
            job.tick();
            await().atMost(Duration.ofSeconds(4)).until(()->date.equals(REQUESTS.get("BSCM04")));
            db.sql("UPDATE t_oa_sync_config SET start_date=?,version=version+1 WHERE id=1").param(day).update();
            var late=done("PARTIAL");
            var timeout=late.items().get(3);
            assertThat(timeout.startDate().toString()).isEqualTo(date);
            assertThat(timeout.reasonCode()).isEqualTo("TIMEOUT");
            var history=service.detail(first.round().roundId()).items();
            assertThat(history.get(3).lastSuccessAt()).isEqualTo(timeout.lastSuccessAt());
            assertThat(history.get(3).finishedAt()).isEqualTo(first.items().get(3).finishedAt());
            assertThat(history.get(4).lastSuccessAt()).isAfter(first.items().get(4).lastSuccessAt());
        } finally { hold.countDown(); }
    }

    private void verifyDispatchIsolation(LocalDate day) {
        var adapters=new ArrayList<>(flows);
        adapters.addFirst(new ScheduledFlowAdapter() {
            public boolean accepts(String flow) {return Set.of("COM04","SER02").contains(flow);}
            public Prepared snapshot(String flow) {
                var settings=new OaSyncSettingsService.Settings(true,url,flow.equals("COM04")?null:day.toString(),
                        5,null,1L,flow);
                return new Prepared(true,1L,settings,(actor,round)->{
                    if (flow.equals("COM04")) throw new AssertionError("缺日期不能全量拉取");
                    throw new RejectedExecutionException();
                });
            }
        });
        var fresh=new OaScheduleCoordinator(plans,rounds,items,clock,adapters,db,transactions,true);
        clock.at(day,31);
        REQUESTS.clear();
        fresh.tick();
        var detail=done("PARTIAL");
        assertThat(REQUESTS.keySet()).containsExactlyInAnyOrder("BSCM04","BSAL05","SER01");
        assertThat(detail.items().getFirst().reasonCode()).isEqualTo("INVALID_CONFIG");
        assertThat(detail.items().getLast().reasonCode()).isEqualTo("DISPATCH_FAILED");
        assertThat(detail.items().getFirst().runId()).isNull();
    }

    private void verifyInterruptedRecovery(OaScheduleTypes.Detail first) {
        // Simulate interrupted delivery and bound batches from both tables. Restore fixtures after checking.
        new TransactionTemplate(transactions).executeWithoutResult(status->{
            status.setRollbackOnly();
            var id=first.round().roundId();
            db.sql("UPDATE t_oa_schedule_round SET state='RUNNING',finished_at=NULL WHERE id=?").param(id).update();
            db.sql("UPDATE t_oa_schedule_item SET state='RUNNING',finished_at=NULL WHERE round_id=?").param(id).update();
            db.sql("""
                UPDATE t_oa_schedule_item SET state='PENDING',support_run_id=NULL,dispatch_snapshot=JSON_OBJECT()
                WHERE round_id=? AND workflow_type='SER02'
                """).param(id).update();
            REQUESTS.clear();
            OaScheduleCompletion.recover(db,clock.utcDateTime());
            OaScheduleCompletion.recover(db,clock.utcDateTime());
            var result=items.list(id);
            assertThat(result.getLast().reasonCode()).isEqualTo("INTERRUPTED");
            assertThat(result.subList(0,4)).allMatch(item->"SUCCEEDED".equals(item.state()));
            assertThat(rounds.get(id).state()).isEqualTo("PARTIAL");
            assertThat(db.sql("SELECT COUNT(dispatch_snapshot) FROM t_oa_schedule_item WHERE round_id=?")
                    .param(id).query(Integer.class).single()).isZero();
            assertThat(REQUESTS).isEmpty();
            // Hide successes only inside this rollback-only transaction to cover a database without prior successes.
            db.sql("UPDATE t_oa_sync_run SET status='FAILED' WHERE status='SUCCEEDED'").update();
            db.sql("UPDATE t_presales_oa_sync_run SET status='FAILED' WHERE status='SUCCEEDED'").update();
            assertThat(items.list(id)).allMatch(item->item.lastSuccessAt()==null);
        });
    }

    private OaScheduleTypes.Detail done(String state) {
        await().atMost(Duration.ofSeconds(20)).until(()->state.equals(service.get().latestRound().state()));
        return service.detail(service.rounds(1,10).items().getFirst().roundId());
    }
}
