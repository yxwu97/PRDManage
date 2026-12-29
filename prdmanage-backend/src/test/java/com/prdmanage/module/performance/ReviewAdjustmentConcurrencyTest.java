package com.prdmanage.module.performance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.performance.review.*;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.*;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.*;

/** Commits real transactions. Run the whole class only against the disposable November E2E snapshot. */
@EnabledIfEnvironmentVariable(named="PRD_ADJUSTMENT_RACE_IT",matches="true")
@SpringBootTest(properties={"prdmanage.review.history-grants=991000:2026-11:FIXTURE",
    "prdmanage.review.valid-tasks-from=2026-11",
    "prdmanage.review.grants=991000:CALCULATE,991000:FEEDBACK,991000:APPROVAL,991000:FREEZE,991001:SELF_CONFIRMATION"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@Execution(ExecutionMode.SAME_THREAD)
@DirtiesContext
class ReviewAdjustmentConcurrencyTest {
    static final String SCHEMA="prdmanage_review_e2e7";
    static final LocalDate MONTH=LocalDate.of(2026,11,1);
    static final CurrentUser ADMIN=new CurrentUser(991000,"e2eadmin","管理员",true);
    static final CurrentUser SELF=new CurrentUser(991001,"e2eself","受考人",false);
    static final CurrentUser LEAD=new CurrentUser(991031,"race-lead","临时组长",false);
    static final long OTHER=991002;
    static final AtomicReference<Runnable> BEFORE_LOCK=new AtomicReference<>(), BEFORE_PUBLISH=new AtomicReference<>();
    static final AtomicReference<Runnable> AFTER_PERIOD_LOCK=new AtomicReference<>();

    @Autowired JdbcTemplate db;
    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;
    @Autowired ReviewTypes dates;
    @Autowired ReviewAdjustmentService adjustments;
    @Autowired MonthlyReviewService monthly;
    @Autowired ReviewFeedbackService feedback;
    @Autowired ReviewFreezeService freezer;
    @Autowired PlatformTransactionManager transactions;

    @DynamicPropertySource static void isolation(DynamicPropertyRegistry props) {
        assertThat(System.getenv("PRD_DB_NAME")).isEqualTo(SCHEMA);
        assertThat(System.getenv("PRD_DB_PORT")).isEqualTo("23437");
        assertThat(System.getenv("PRD_REDIS_PORT")).isEqualTo("26437");
        String root=System.getenv("PRD_FILES_ROOT");
        assertThat(root).isNotBlank();
        assertThat(Path.of(root)).isAbsolute().isDirectory();
        props.add("spring.datasource.url",()->"jdbc:mysql://127.0.0.1:23437/"+SCHEMA
                +"?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true");
        props.add("spring.data.redis.host",()->"127.0.0.1");
        props.add("spring.data.redis.port",()->26437);
        props.add("prdmanage.redis-prefix",()->"race-review-test:");
        props.add("prdmanage.files.root",()->root);
        props.add("prdmanage.files.cleanup-interval",()->"PT24H");
        props.add("spring.flyway.enabled",()->false);
        props.add("spring.sql.init.mode",()->"never");
    }

    @BeforeAll void checkDisposableSnapshot() {
        assertThat(db.queryForObject("SELECT CONCAT(DATABASE(),':',@@port)",String.class)).isEqualTo(SCHEMA+":23437");
        assertThat(db.queryForList("SELECT user_no FROM t_user WHERE id BETWEEN 991000 AND 991002 ORDER BY id",
                String.class)).containsExactly("e2eadmin","e2eself","e2eother");
        assertThat(count("SELECT COUNT(*) FROM t_user WHERE id=991031")).isZero();
        assertThat(count("SELECT COUNT(*) FROM t_review_write_request WHERE request_id LIKE 'race53-%'")).isZero();
        assertThat(count("""
                SELECT COUNT(*) FROM t_review_period p JOIN t_review_sheet s ON s.month=p.month AND s.revision=p.revision
                WHERE p.month=? AND p.rule_version='2' AND p.state='READY' AND s.state='READY'
                AND s.user_id IN (991001,991002) AND s.approval IS NULL AND s.self_confirmation IS NULL
                """,MONTH)).isEqualTo(2);
        assertThat(count("""
                SELECT COUNT(*) FROM t_review_sheet s JOIN t_review_line l ON l.sheet_id=s.id
                JOIN t_review_task t ON t.sheet_id=s.id AND t.indicator=l.indicator
                WHERE s.month=? AND s.revision=? AND s.user_id=991001 AND l.indicator='SUPPORT' AND l.score=50.50
                """,MONTH,version(SELF.id()).revision)).isEqualTo(40);
        assertThat(dates.current()).isAfter(MONTH);
    }

    // Retain the real SQL and locks. These one-shot hooks provide deterministic transaction boundaries.
    @TestConfiguration(proxyBeanMethods=false)
    static class Boundaries {
        @Bean @Primary ReviewPeriodMapper periodBoundary(JdbcClient jdbc) {
            return new ReviewPeriodMapper(jdbc) {
                @Override public Optional<Period> lock(LocalDate month) {
                    var locked=super.lock(month);
                    var hook=AFTER_PERIOD_LOCK.getAndSet(null);
                    if (hook!=null) hook.run();
                    return locked;
                }
            };
        }
        @Bean @Primary ReviewPublicationMapper racePublisher(JdbcClient jdbc) {
            return new ReviewPublicationMapper(jdbc) {
                @Override public void lockSources() {
                    Runnable hook=BEFORE_LOCK.getAndSet(null);
                    if (hook!=null) hook.run();
                    super.lockSources();
                }
                @Override public int publish(long revision,String rule,String marks,LocalDate cutoff,
                                             String state,long actor,LocalDate month,long version) {
                    Runnable hook=BEFORE_PUBLISH.getAndSet(null);
                    if (hook!=null) hook.run();
                    return super.publish(revision,rule,marks,cutoff,state,actor,month,version);
                }
            };
        }
    }

    private long count(String sql,Object... args) { return db.queryForObject(sql,Long.class,args); }
    private record Version(long revision,long period,long sheet) {}
    private Version version(long user) {
        return db.queryForObject("""
                SELECT p.revision,p.version,s.version FROM t_review_period p
                JOIN t_review_sheet s ON s.month=p.month AND s.revision=p.revision
                WHERE p.month=? AND s.user_id=?
                """,(rs,n)->new Version(rs.getLong(1),rs.getLong(2),rs.getLong(3)),MONTH,user);
    }

    private ObjectNode body(String id,Version v) {
        return json.createObjectNode().put("requestId","race53-"+id).put("revision",""+v.revision).put("version",""+v.sheet);
    }

    private ObjectNode adjustment(String id,long user,String indicator,String operation) {
        var v=version(user);
        return body(id,v).put("periodVersion",""+v.period).put("userId",""+user).put("description","复核-"+id)
                .put("indicator",indicator).put("operation",operation);
    }

    private ObjectNode set(String id,String amount) {
        var data=adjustment(id,SELF.id(),"SUPPORT","SET");
        long input=count("""
                SELECT id FROM t_review_input WHERE month=? AND revision=? AND source_type='SER01'
                    AND source_key='DEMO-02' AND overdue_days=2
                """,MONTH,data.get("revision").asLong());
        return data.put("inputId",""+input).put("fixedDeduction",new BigDecimal(amount));
    }

    private ObjectNode training(String id,long user) {
        var data=adjustment(id,user,"TRAINING","ADD");
        data.putObject("event").put("kind","PLANNED").put("quantity",1).put("provider","验收").put("evidenceRef",id);
        return data;
    }

    private JsonNode write(JsonNode command) { return adjustments.change(ADMIN,MONTH,command); }
    private JsonNode calculate(String id,Version v) {
        return monthly.calculate(ADMIN,MONTH,Map.of("requestId","race53-"+id,"revision",""+v.revision));
    }
    private JsonNode freeze(String id,Version v) {
        return freezer.freeze(ADMIN,MONTH,Map.of("requestId","race53-"+id,"revision",""+v.revision,"version",""+v.period));
    }

    private record Result(long connection,int status,JsonNode receipt) {}
    private Result session(CyclicBarrier start,Supplier<JsonNode> task) {
        var tx=new TransactionTemplate(transactions);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        long[] connection=new long[1];
        try {
            return tx.execute(status->{
                connection[0]=count("SELECT CONNECTION_ID()");
                try { start.await(15,SECONDS); }
                catch (Exception ex) { throw new AssertionError("并发会话未就绪",ex); }
                return new Result(connection[0],200,task.get());
            });
        } catch (ApiException ex) {
            return new Result(connection[0],ex.status().value(),null);
        }
    }

    private List<Result> race(Supplier<JsonNode> first,Supplier<JsonNode> second) throws Exception {
        var barrier=new CyclicBarrier(2);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var left=pool.submit(()->session(barrier,first));
            var right=pool.submit(()->session(barrier,second));
            var results=List.of(left.get(40,SECONDS),right.get(40,SECONDS));
            assertThat(results).extracting(Result::connection).doesNotHaveDuplicates();
            return results;
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(20,SECONDS)).isTrue();
        }
    }

    private void oneWinner(List<Result> results) {
        assertThat(results).extracting(Result::status).containsExactlyInAnyOrder(200,409);
    }

    private void refused(int status,Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ApiException.class,
                ex->assertThat(ex.status().value()).isEqualTo(status));
    }

    private void once(String id) {
        String request="race53-"+id;
        assertThat(count("SELECT COUNT(*) FROM t_review_adjustment_change WHERE month=? AND request_id=?",MONTH,request)).isOne();
        assertThat(count("""
                SELECT COUNT(*) FROM t_review_write_request w JOIN t_operation_log a
                ON a.target_type='REVIEW_REQUEST' AND a.target_id=w.id
                WHERE w.request_id=? AND w.state='SUCCEEDED' AND w.action=a.action
                """,request)).isOne();
    }

    private List<Long> ledger() {
        return List.of(version(SELF.id()).revision,version(SELF.id()).period,
            count("SELECT COUNT(*) FROM t_review_sheet WHERE month=?",MONTH),
            count("SELECT COUNT(*) FROM t_review_input WHERE month=?",MONTH),
            count("SELECT COUNT(*) FROM t_review_task"),count("SELECT COUNT(*) FROM t_review_line"),
            count("SELECT COUNT(*) FROM t_review_event"),count("SELECT COUNT(*) FROM t_review_owner"),
            count("SELECT COUNT(*) FROM t_review_adjustment_change"),count("SELECT COUNT(*) FROM t_review_write_request"),
            count("SELECT COUNT(*) FROM t_operation_log WHERE target_type='REVIEW_REQUEST'"));
    }

    @Test @Order(1) void sameRequestRunsOnceAndDifferentBodyWithTheSameIdConflicts() throws Exception {
        var initial=version(SELF.id());
        var same=set("replay","0");
        var results=race(()->write(same),()->write(same.deepCopy()));
        assertThat(results).extracting(Result::status).containsExactly(200,200);
        assertThat(results.getFirst().receipt).isEqualTo(results.getLast().receipt);
        once("replay");
        assertThat(version(SELF.id()).revision).isEqualTo(initial.revision+1);
        var changed=set("mismatch","0.25");
        var other=changed.deepCopy().put("description","不同说明").put("fixedDeduction",new BigDecimal("0.50"));
        oneWinner(race(()->write(changed),()->write(other)));
        once("mismatch");
        assertThat(version(SELF.id()).revision).isEqualTo(initial.revision+2);
        refused(409,()->write(same.deepCopy().put("requestId","race53-stale")));
    }

    @Test @Order(2) void calculationAndFeedbackCannotOverwriteTheOtherWritersRevision() throws Exception {
        var initial=version(SELF.id());
        var adjust=set("vs-calc","0.75");
        oneWinner(race(()->calculate("calc",initial),()->write(adjust)));
        var current=version(SELF.id());
        assertThat(current.revision).isEqualTo(initial.revision+1);
        var patch=body("feedback",current).put("feedback","校对意见");
        var second=set("vs-feedback","0.30");
        var results=race(()->feedback.save(ADMIN,MONTH,SELF.id(),patch),()->write(second));
        oneWinner(results);
        var after=version(SELF.id());
        if (results.getFirst().status==200) {
            assertThat(after).isEqualTo(new Version(current.revision,current.period,current.sheet+1));
            assertThat(db.queryForObject("SELECT feedback FROM t_review_sheet WHERE month=? AND user_id=? AND revision=?",
                    String.class,MONTH,SELF.id(),current.revision)).isEqualTo("校对意见");
        } else {
            assertThat(after.revision).isEqualTo(current.revision+1);
            once("vs-feedback");
        }
    }

    private static void await(CountDownLatch latch) {
        try { assertThat(latch.await(15,SECONDS)).isTrue(); }
        catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new AssertionError(ex); }
    }

    @Test @Order(3) void sourceCommitBetweenAssemblyAndVerificationCancelsTheCandidate() throws Exception {
        var before=ledger();
        var command=set("source","0.10");
        var ready=new CountDownLatch(1);
        var committed=new CountDownLatch(1);
        BEFORE_LOCK.set(()->{ ready.countDown(); await(committed); });
        var results=race(()->write(command),()->{
            await(ready);
            ReviewSourceLock.lock(jdbc);
            assertThat(db.update("""
                    UPDATE t_review_coverage SET checked_at=DATE_ADD(checked_at,INTERVAL 1 SECOND)
                    WHERE workflow_type='SER01' AND run_id=991007 AND cutoff_date='2026-11-30'
                    """)).isOne();
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { committed.countDown(); }
            });
            return json.createObjectNode();
        });
        assertThat(results).extracting(Result::status).containsExactly(409,200);
        assertThat(ledger()).isEqualTo(before);
        refused(409,()->write(command));
        calculate("after-source",version(SELF.id()));
    }

    @Test @Order(4) void failureAfterHistoryBindingBeforePublishRollsBackTheWholeUnit() {
        var before=ledger();
        var command=set("rollback","0.05");
        BEFORE_PUBLISH.set(()->{
            assertThat(count("""
                    SELECT COUNT(*) FROM t_review_adjustment_change c JOIN t_review_task t ON t.adjustment_change_id=c.id
                    WHERE c.request_id='race53-rollback'
                    """)).isOne();
            throw new IllegalStateException("T053 publication interrupted");
        });
        assertThatThrownBy(()->write(command)).isInstanceOf(IllegalStateException.class)
                .hasMessage("T053 publication interrupted");
        assertThat(ledger()).isEqualTo(before);
        write(command);
        once("rollback");
    }

    private void createTestLead() {
        db.update("""
            INSERT INTO t_department(id,parent_id,dept_no,name,status,create_time,update_time)
            SELECT 991031,id,'race53','验收组','ACTIVE',NOW(),NOW() FROM t_department WHERE dept_no='ROOT'
            """);
        db.update("""
            INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time)
            VALUES(991031,'race-lead','验收组长',991031,'ACTIVE',0,'locked',NOW(),NOW())
            """);
        db.update("""
            INSERT INTO t_role(id,role_code,name,role_source,status,create_time,update_time)
            VALUES(991031,'TEST_RACE_LEAD','验收可见范围','CUSTOM','ACTIVE',NOW(),NOW())
            """);
        db.update("INSERT INTO t_user_role(user_id,role_id,create_time) VALUES(991031,991031,NOW())");
        for (String module:List.of("PERFORMANCE","PERFORMANCE_ADJUSTMENT")) {
            db.update("""
                INSERT INTO t_role_permission(role_id,module_code,permission_kind,permission_code,create_time)
                VALUES(991031,?,'ACTION','VIEW',NOW())
                """,module);
            db.update("""
                INSERT INTO t_role_data_scope(role_id,module_code,scope_code,create_time,update_time)
                VALUES(991031,?,'ALL',NOW(),NOW())
                """,module);
        }
    }

    private void role(LocalDate month,Integer role) {
        db.update("""
            INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
            VALUES(991031,?,?,1,991000,NOW()) ON DUPLICATE KEY UPDATE role_id=?,version=version+1
            """,month,role,role);
    }

    @Test @Order(5) void retriesOfBothEntryPointsRecheckCurrentLeaderAndViewRights() {
        createTestLead();
        var current=dates.current();
        role(current.plusMonths(1),-102);
        var list=training("lead-list",SELF.id());
        var group=body("lead-group",version(SELF.id())).put("indicator","STANDARD").put("confirmedZero",true);
        group.putArray("events");
        Runnable save=()->adjustments.change(LEAD,MONTH,list);
        Runnable put=()->monthly.events(LEAD,MONTH,SELF.id(),group);
        refused(403,save);
        refused(403,put);
        role(current,-102);
        // Simulate the target state visible after the lock wait. The failed command also
        // rolls these fixture writes back, preserving the original suite's later checks.
        var previous=ledger();
        AFTER_PERIOD_LOCK.set(()->{
            db.update("""
                INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
                VALUES(991001,?,-103,2,991000,NOW()) ON DUPLICATE KEY UPDATE role_id=-103,version=version+1
                """,MONTH);
            db.update("""
                INSERT INTO t_review_refresh(month,role_seq,applied_role_seq,state)
                VALUES (?,1,0,'BLOCKED') ON DUPLICATE KEY UPDATE role_seq=role_seq+1,state='BLOCKED'
                """,MONTH);
        });
        refused(403,save);
        assertThat(AFTER_PERIOD_LOCK.get()).isNull();
        assertThat(ledger()).isEqualTo(previous);
        save.run();
        group.put("revision",""+version(SELF.id()).revision).put("version",""+version(SELF.id()).sheet);
        var full=monthly.events(LEAD,MONTH,SELF.id(),group);
        assertThat(full.has("pendingCount")).isTrue();
        var after=ledger();
        save.run();
        var department=db.queryForObject("SELECT department_id FROM t_user WHERE id=991001",Long.class);
        db.update("UPDATE t_user SET department_id=991031 WHERE id=991001");
        db.update("UPDATE t_role_data_scope SET scope_code='DEPT_ONLY' WHERE role_id=991031");
        var replay=monthly.events(LEAD,MONTH,SELF.id(),group);
        assertThat(replay.has("pendingCount")).isFalse();
        assertThat(replay.path("revision")).isEqualTo(full.path("revision"));
        role(current,-104);
        refused(403,save);
        refused(403,put);
        role(current,null);
        refused(403,save);
        refused(403,put);
        role(current,-102);
        db.update("DELETE FROM t_role_permission WHERE role_id=991031 AND module_code='PERFORMANCE_ADJUSTMENT'");
        // FR-011/SC-004: an active lead retains team duties without the separate menu grant.
        // Only the adjustment list gains this scope. The monthly sheet still needs original access.
        save.run();
        refused(403,put);
        assertThat(ledger()).isEqualTo(after);
        role(current,null);
        refused(403,save);
        refused(403,put);
        db.update("UPDATE t_user SET department_id=? WHERE id=991001",department);
        assertThat(ledger()).isEqualTo(after);
    }

    private List<Map<String,Object>> signedEvidence() {
        return db.queryForList("""
                SELECT s.self_confirmation,s.approval,s.total,l.score,i.source_type,i.source_key,i.overdue_days,
                       t.effective_deduction,t.adjustment_change_id
                FROM t_review_period p JOIN t_review_sheet s ON s.month=p.month AND s.revision=p.revision
                JOIN t_review_task t ON t.sheet_id=s.id JOIN t_review_input i ON i.id=t.input_id
                JOIN t_review_line l ON l.sheet_id=s.id AND l.indicator=t.indicator
                WHERE p.month=? AND s.user_id=? ORDER BY i.source_type,i.source_key
                """,MONTH,SELF.id());
    }

    @Test @Order(6) void signatureAndApprovalProtectOnlyTheConfirmedEmployee() throws Exception {
        var initial=version(SELF.id());
        var signed=body("sign",initial).put("selfConfirmation","本人确认");
        var edit=set("vs-sign","0.20");
        var first=race(()->feedback.save(SELF,MONTH,SELF.id(),signed),()->write(edit));
        oneWinner(first);
        if (first.getFirst().status!=200) feedback.save(SELF,MONTH,SELF.id(),
                body("sign-again",version(SELF.id())).put("selfConfirmation","本人确认"));
        var approve=body("approve",version(SELF.id())).put("approval","审核通过");
        var blocked=set("vs-approval","0.40");
        var second=race(()->feedback.save(ADMIN,MONTH,SELF.id(),approve),()->write(blocked));
        assertThat(second).extracting(Result::status).containsExactly(200,409);
        var evidence=signedEvidence();
        assertThat(evidence).hasSize(40);
        assertThat(evidence.getFirst()).containsEntry("self_confirmation","本人确认").containsEntry("approval","审核通过");
        refused(409,()->write(set("protected","0.15")));
        write(training("other",OTHER));
        assertThat(signedEvidence()).isEqualTo(evidence);
    }

    @Test @Order(7) void freezingAndAdjustmentSerializeAndFrozenMonthRefusesBothEntryPoints() throws Exception {
        var current=version(OTHER);
        var event=training("vs-freeze",OTHER);
        var results=race(()->freeze("freeze",current),()->write(event));
        oneWinner(results);
        if (results.getFirst().status!=200) freeze("freeze-again",version(OTHER));
        assertThat(db.queryForObject("SELECT state FROM t_review_period WHERE month=?",String.class,MONTH))
            .isEqualTo("FROZEN");
        var frozen=ledger();
        refused(409,()->write(training("already-frozen",OTHER)));
        var group=body("frozen-group",version(OTHER)).put("indicator","STANDARD").put("confirmedZero",true);
        group.putArray("events");
        refused(409,()->monthly.events(ADMIN,MONTH,OTHER,group));
        assertThat(ledger()).isEqualTo(frozen);
        assertThat(count("SELECT COUNT(*) FROM t_review_sheet WHERE month=? AND revision=? AND state<>'FROZEN'",
                MONTH,version(OTHER).revision)).isZero();
    }
}
