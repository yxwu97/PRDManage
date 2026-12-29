package com.prdmanage.module.performance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.issue.OaWorkflowClient;
import com.prdmanage.module.performance.review.*;
import java.time.LocalDate;
import java.util.*;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties={"prdmanage.review.history-grants=8950000:2026-11:FIXTURE",
    "prdmanage.review.grants=8950000:CALCULATE"})
@DirtiesContext
@Transactional
@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
@EnabledIfEnvironmentVariable(named="PRD_REVIEW_BENCHMARK",matches="true")
class ReviewBenchmarkIntegrationTest {
    private static final CurrentUser ADMIN = new CurrentUser(8950000,"benchmark-admin","测试管理",true);
    private static final LocalDate MONTH = LocalDate.of(2026,11,1);
    private static final LocalDate END = MONTH.withDayOfMonth(30);
    private static final int SAMPLES = 100;
    private static final String FILTER = "BENCH-RD-";

    @TestConfiguration
    static class FixedDate {
        @Bean @Primary BusinessClock benchmarkDate() {
            return new BusinessClock() {
                @Override public LocalDate businessDate() { return END; }
            };
        }
    }

    @DynamicPropertySource
    static void isolation(DynamicPropertyRegistry registry) { PerformanceIntegrationTest.isolation(registry); }

    @Autowired JdbcTemplate db;
    @Autowired MonthlyReviewService reviews;
    @Autowired ReviewQueryService query;
    @Autowired ReviewAdjustmentQueryService adjustments;
    @Autowired ReviewAdjustmentService changes;
    @Autowired PerformanceService legacy;
    @Autowired ReviewCoverageReconciler coverage;
    @MockBean OaWorkflowClient oa;

    private void seed() {
        assertThat(db.queryForObject("SELECT DATABASE()",String.class)).isEqualTo("prdmanage_performance_it");
        for (String table : List.of("t_rd_task","t_review_member","t_review_observation","t_review_coverage","t_review_period"))
            assertThat(db.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class)).as(table).isZero();
        assertThat(db.queryForObject("SELECT state FROM t_review_cutover WHERE id=1 AND activation_month IS NULL",String.class))
                .isEqualTo("DISABLED");
        assertThat(db.update("""
            INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time)
            WITH RECURSIVE seq(n) AS (SELECT 0 UNION ALL SELECT n+1 FROM seq WHERE n<100)
            SELECT 8950000+n,IF(n=0,'benchmark-admin',CONCAT('BENCH-RD-',n)),CONCAT('测试',n),
                   d.id,'ACTIVE',n=0,'locked',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3) FROM seq JOIN t_department d ON d.dept_no='ROOT'
            """)).isEqualTo(101);
        assertThat(db.update("""
            INSERT INTO t_user_role(user_id,role_id,create_time)
            SELECT u.id,r.id,UTC_TIMESTAMP(3) FROM t_user u JOIN t_role r ON r.role_code='RD_ENGINEER'
            WHERE u.id BETWEEN 8950001 AND 8950100
            """)).isEqualTo(100);
        db.update("""
            INSERT INTO t_rd_project(id,project_no,name,manager_id,project_type,development_type,project_size,status,create_time,update_time)
            VALUES(8950001,'BENCH-P','性能样本',8950001,'SOFTWARE','ITERATION','SMALL','IN_PROGRESS','2026-10-01',UTC_TIMESTAMP(3))
            """);
        assertThat(db.update("""
            INSERT INTO t_rd_task(id,project_id,task_no,name,status,planned_end_date,actual_end_date,create_time,update_time)
            WITH RECURSIVE seq(n) AS (SELECT 0 UNION ALL SELECT n+1 FROM seq WHERE n<99)
            SELECT 8951000+a.n*100+b.n,8950001,CONCAT('T-',a.n,'-',b.n),'性能样本',
                   IF(MOD(b.n,2)=0,'COMPLETED','IN_PROGRESS'),'2026-11-29',
                   IF(MOD(b.n,2)=0,'2026-11-29',NULL),'2026-11-01',UTC_TIMESTAMP(3)
            FROM seq a CROSS JOIN seq b
            """)).isEqualTo(10000);
        db.update("""
            INSERT INTO t_rd_task_participant(task_id,role,user_id,create_time)
            SELECT id,'OWNER',8950001+((id-8951000) DIV 100),UTC_TIMESTAMP(3) FROM t_rd_task
            """);
    }

    private void activate() {
        db.update("""
            INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
            SELECT u.id,?,r.id,1,8950000,UTC_TIMESTAMP(3) FROM t_user u JOIN t_review_role r ON r.code='RD_MEMBER'
            WHERE u.id BETWEEN 8950001 AND 8950100
            """,MONTH);
        db.update("""
            UPDATE t_review_cutover SET activation_month=?,state='ACTIVE',archive_batch='benchmark',
                check_summary=JSON_OBJECT('isolated',true) WHERE id=1
            """,MONTH);
        long run = 8950200;
        for(String type : List.of("COM04","BSAL05","SER01","SER02","BSCM04")) {
            run++;
            boolean issue = "BSCM04".equals(type);
            String table = issue ? "t_oa_sync_run" : "t_presales_oa_sync_run";
            db.update("INSERT INTO "+table+"(id,started_by,config_snapshot,status,stage,started_at,finished_at"
                +(issue?"":",workflow_type")+") VALUES(?,8950000,'{}','SUCCEEDED','DONE','2026-11-30 03:00:00',"
                +"'2026-11-30 04:00:00'"+(issue?"":",'"+type+"'")+")",run);
            coverage.finished(type,run);
            assertThat(coverage.reconcile(ADMIN,type,run,END,"benchmark-empty-"+type,Map.of()).state()).isEqualTo("COMPLETE");
        }
    }

    private record Counters(long selects, long reads) {}
    private Counters counters() {
        return db.query("""
            SHOW SESSION STATUS WHERE Variable_name IN ('Com_select','Handler_read_first','Handler_read_key',
                'Handler_read_next','Handler_read_prev','Handler_read_rnd','Handler_read_rnd_next','Handler_read_last')
            """,rs->{
            long selects = 0, reads = 0;
            while (rs.next()) {
                if ("Com_select".equalsIgnoreCase(rs.getString(1))) selects = rs.getLong(2);
                else reads += rs.getLong(2);
            }
            return new Counters(selects,reads);
        });
    }

    private record Sample(long micros,long selects,long reads) {}
    private Sample measure(Runnable request) {
        var before = counters();
        long start = System.nanoTime();
        request.run();
        long elapsed = (System.nanoTime()-start)/1000;
        var after = counters();
        return new Sample(elapsed,after.selects()-before.selects(),after.reads()-before.reads());
    }

    private long[] run(String label, IntFunction<Integer> list, Supplier<Object> detail) {
        List<Runnable> calls = List.of(()->assertThat(list.apply(10)).isEqualTo(10),
            ()->assertThat(list.apply(20)).isEqualTo(20),()->assertThat(detail.get()).isNotNull());
        for(int n=0;n<10;n++) calls.forEach(Runnable::run);
        var results = List.of(new ArrayList<Sample>(),new ArrayList<Sample>(),new ArrayList<Sample>());
        for(int n=0;n<SAMPLES;n++) {
            for(int i=0;i<3;i++) {
                int idx = (n+i)%3;
                results.get(idx).add(measure(calls.get(idx)));
            }
        }
        long[] p95 = new long[3];
        for(int i=0;i<3;i++) {
            var stats = results.get(i);
            p95[i] = stats.stream().mapToLong(Sample::micros).sorted().toArray()[94];
            var sql = stats.stream().mapToLong(Sample::selects).summaryStatistics();
            assertThat(sql.getMin()).isPositive();
            System.out.printf(Locale.ROOT,"REVIEW_BENCH %s %s n=100 p95_us=%d selects=%d..%d avg_handler_reads=%.1f%n",
                label,List.of("list10","list20","detail").get(i),p95[i],sql.getMin(),sql.getMax(),
                stats.stream().mapToLong(Sample::reads).average().orElseThrow());
        }
        if ("review".equals(label)) assertThat(results.get(1).stream().mapToLong(Sample::selects).max().orElseThrow())
                .isLessThanOrEqualTo(results.get(0).stream().mapToLong(Sample::selects).min().orElseThrow());
        return p95;
    }

    private void seedMixedReview() {
        seed();
        activate();
        db.update("UPDATE t_review_assignment SET role_id=-104 WHERE user_id=8950100");
        long run=8950200;
        for (String flow:List.of("COM04","BSAL05","SER01","SER02","BSCM04")) {
            db.update("""
                INSERT INTO t_review_oa_fact(workflow_type,danh,source_id,run_id,observed_at,node_name,plan_on,
                    completed_at,completion_field,digest,quality,owner_ids)
                VALUES(?,'0001',?,?,'2026-11-30 04:00:00','00结束','2026-11-28',
                    '2026-11-29','test','benchmark','DONE','[8950001,8950002]')
                """,flow,++run,run);
        }
        db.update("""
            INSERT INTO t_review_observation SELECT workflow_type,run_id,danh,id FROM t_review_oa_fact
            WHERE run_id BETWEEN 8950201 AND 8950205
            """);
        reviews.calculate(ADMIN,MONTH,Map.of("requestId","mixed-1"));
        assertThat(db.update("""
            INSERT INTO t_review_event(sheet_id,event_key,indicator,kind,quantity,recognized_points,provider,evidence_ref,status)
            WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<20)
            SELECT s.id,CONCAT('bench-',n),IF(n=20,'PROPOSAL',ELT(1+MOD(n,3),'STANDARD','TRAINING','CUSTOMER')),
                IF(n=20,'PROPOSAL',ELT(1+MOD(n,3),'VIOLATION','EXTRA','GENERAL')),1,IF(n=20,0,NULL),
                '性能样本',CONCAT('sample-',n),'VERIFIED'
            FROM t_review_sheet s CROSS JOIN seq WHERE s.month=? AND s.revision=1 AND s.user_id BETWEEN 8950001 AND 8950100
            """,MONTH)).isEqualTo(2000);
        db.update("""
            INSERT INTO t_review_event(sheet_id,event_key,indicator,kind,quantity,provider,evidence_ref,status)
            SELECT id,'management','MANAGEMENT','VIOLATION',1,'绩效样本','lead','VERIFIED'
            FROM t_review_sheet WHERE user_id=8950100 AND month=? AND revision=1
            """,MONTH);
        reviews.calculate(ADMIN,MONTH,Map.of("requestId","mixed-2","revision","1"));
    }

    private ReviewAdjustmentTypes.Listing mixed(int size,int number) {
        return adjustments.list(ADMIN,MONTH,new ReviewAdjustmentTypes.Query(null,null,null,"2",number,size));
    }

    // Capture the exact application statements outside timed samples, without changing mapper code.
    private void explainMixed() {
        var logger=(Logger) LoggerFactory.getLogger(JdbcTemplate.class);
        var level=logger.getLevel();
        boolean propagate=logger.isAdditive();
        var statements=new ListAppender<ILoggingEvent>();
        statements.start();
        logger.addAppender(statements);
        try {
            logger.setAdditive(false);
            logger.setLevel(Level.DEBUG);
            mixed(10,1);
        } finally {
            logger.detachAppender(statements);
            logger.setLevel(level);
            logger.setAdditive(propagate);
            statements.stop();
        }
        String label="Executing prepared SQL statement [";
        var queries=statements.list.stream().map(ILoggingEvent::getFormattedMessage)
                .filter(s->s.startsWith(label) && s.contains("UNION ALL"))
                .map(s->s.substring(label.length(),s.length()-1)).toList();
        assertThat(queries).hasSize(2);
        for (String sql:queries) {
            boolean page=sql.contains("LIMIT");
            var args=new ArrayList<Object>(List.of(MONTH,2,MONTH,2));
            if (page) args.addAll(List.of(10,0));
            for (var row:db.queryForList("EXPLAIN "+sql,args.toArray())) {
                System.out.printf("ADJUSTMENT_EXPLAIN %s id=%s table=%s type=%s key=%s rows=%s extra=%s%n",
                        page?"page":"count",row.get("id"),row.get("table"),row.get("type"),row.get("key"),
                        row.get("rows"),row.get("Extra"));
            }
        }
    }

    @Test void mixedAdjustmentBenchmark() {
        seedMixedReview();
        var first=mixed(100,1);
        int total=first.page().total();
        int expected=db.queryForObject("""
            SELECT COUNT(*) FROM t_review_task t JOIN t_review_input i ON i.id=t.input_id
            WHERE i.month=? AND i.revision=2 AND i.state='INCLUDED' AND i.overdue_days>0
            """,Integer.class,MONTH)+2001;
        assertThat(total).isEqualTo(expected);
        System.out.printf("ADJUSTMENT_BENCH date=%s people=100 rd=10000 oa_shared=5 manual=2001 total=%d%n",END,total);
        explainMixed();
        long calls=-1;
        for (int size:List.of(10,20,50,100)) {
            var rows=new ArrayList<Map<String,Object>>();
            for (int page=1;page<=100/size;page++) rows.addAll(mixed(size,page).page().items());
            assertThat(rows).isEqualTo(first.page().items());
            var sample=measure(()->assertThat(mixed(size,1).page().total()).isEqualTo(total));
            if (calls==-1) calls=sample.selects();
            assertThat(sample.selects()).isPositive().isEqualTo(calls);
            System.out.printf("ADJUSTMENT_BENCH list%d us=%d selects=%d reads=%d%n",
                    size,sample.micros(),sample.selects(),sample.reads());
        }
        var target=new ReviewAdjustmentTypes.Query("RD","8950001",null,"2",1,10);
        var key=new ReviewAdjustmentTypes.Location(null,"RD_TASK","8951001",null,null,null);
        var row=adjustments.detail(ADMIN,MONTH,target,key);
        var detail=measure(()->assertThat(adjustments.detail(ADMIN,MONTH,target,key)).isEqualTo(row));
        var command=JsonNodeFactory.instance.objectNode().put("requestId","mixed-save").put("indicator","RD")
                .put("userId","8950001").put("operation","SET").put("fixedDeduction",0)
                .put("revision","2").put("version",row.get("version").toString()).put("periodVersion",first.periodVersion())
                .put("inputId",row.get("inputId").toString()).put("description","基准测试");
        var save=measure(()->assertThat(changes.change(ADMIN,MONTH,command).path("revision").asText()).isEqualTo("3"));
        var next=new ReviewAdjustmentTypes.Query("RD","8950001",null,"3",1,10);
        assertThat(adjustments.detail(ADMIN,MONTH,next,key).get("fixedDeduction").toString()).isEqualTo("0.00");
        verifyNoInteractions(oa);
        System.out.printf("ADJUSTMENT_BENCH detail_us=%d selects=%d reads=%d save_us=%d selects=%d reads=%d oa_calls=0%n",
                detail.micros(),detail.selects(),detail.reads(),save.micros(),save.selects(),save.reads());
    }

    @Test void sameSessionBenchmark() {
        seed();
        var old = run("legacy-rd",size->legacy.tasks(ADMIN,"2026-11",FILTER,false,false,1,size).items().size(),
                ()->legacy.taskScoreDetail(ADMIN,8950001,"2026-11"));
        activate();
        var monthly = measure(()->assertThat(reviews.calculate(ADMIN,MONTH,Map.of("requestId","bench-1"))
                .path("revision").asText()).isEqualTo("1"));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_input WHERE month=?",Integer.class,MONTH)).isEqualTo(10000);
        System.out.printf("REVIEW_BENCH month_us=%d selects=%d handler_reads=%d%n",monthly.micros(),monthly.selects(),monthly.reads());
        var current = run("review",size->{
            var response = (Map<?,?>)query.list(ADMIN,MONTH,"RD_MEMBER",FILTER,1,size);
            var page = (PageResult<?>) response.get("page");
            assertThat(page.total()).isEqualTo(100);
            return page.items().size();
        },()->query.sheet(ADMIN,MONTH,8950001,"1"));
        verifyNoInteractions(oa);
        for(int i=0;i<3;i++) System.out.printf("REVIEW_BENCH %s inspect_above_120pct=%b oa_calls=0%n",
                List.of("list10","list20","detail").get(i),current[i]*5>old[i]*6);
    }
}
