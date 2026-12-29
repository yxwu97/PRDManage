package com.prdmanage.module.performance;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.module.performance.review.ReviewCoverageReconciler;
import com.prdmanage.module.performance.review.ReviewCoverageController;
import com.prdmanage.module.performance.review.ReviewOaFactMapper;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties="prdmanage.review.grants=981021:CALCULATE")
@Transactional
@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
class ReviewCoverageIntegrationTest {
    @org.junit.jupiter.api.io.TempDir static java.nio.file.Path directory;
    @DynamicPropertySource
    static void isolation(DynamicPropertyRegistry registry) {
        PerformanceIntegrationTest.isolation(registry);
        registry.add("prdmanage.review.manifest-directory",()->directory.toString());
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired ReviewOaFactMapper facts;
    @Autowired ReviewCoverageReconciler coverage;
    @Autowired ReviewCoverageController controller;
    @Autowired com.prdmanage.module.performance.review.ReviewRdTaskMapper rd;
    @Autowired com.prdmanage.common.BusinessClock clock;

    @Test void successfulRunsOnlyAndCoverageIsBoundToTheOwnerSnapshot() throws Exception {
        var today = clock.businessDate();
        var admin = new com.prdmanage.common.CurrentUser(981021,"review-oa","核对人员",true);
        assertThat(jdbc.queryForObject("SELECT DATABASE()",String.class)).isEqualTo("prdmanage_performance_it");
        jdbc.update("""
            INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time)
            SELECT 981021,'review-oa','核对人员',id,'ACTIVE',TRUE,'locked',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)
            FROM t_department WHERE dept_no='ROOT'
            """);
        jdbc.update("""
            INSERT INTO t_presales_support(id,support_no,title,status,proposed_by,proposed_on,requirement_html,create_time,update_time)
            VALUES(981022,'review-oa','核对样本','IN_PROGRESS',981021,?,'测试',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
            """,today);
        jdbc.update("INSERT INTO t_presales_support_participant(support_id,role,user_id,create_time) VALUES(981022,'OWNER',981021,UTC_TIMESTAMP(3))");
        var rows = JsonNodeFactory.instance.arrayNode();
        var row = rows.addObject().put("NODENAME","05D工程师处理").put("SHENQRQ",today.minusDays(7).toString())
                .put("TJRQ05D",today.toString());
        jdbc.update("INSERT INTO t_review_period(month,cutoff_date,state,revision) VALUES(?,?,'FROZEN',1)",
                today.withDayOfMonth(1),today);
        for (long run : new long[]{981023,981024,981025,981026}) {
            jdbc.update("""
                INSERT INTO t_presales_oa_sync_run(id,started_by,config_snapshot,status,stage,started_at,finished_at)
                VALUES(?,981021,'{}',?,'DONE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """,run,run==981025 ? "PARTIAL_FAILED" : "SUCCEEDED");
            if (run>=981025) row.put("NODENAME","06任务关闭");
            facts.observe("SER01","review-oa",981022,run,rows);
            coverage.finished("SER01",run);
            var task = facts.load(today).stream().filter(t->t.sourceKey().equals("review-oa")).findFirst().orElseThrow();
            assertThat(task.owners()).containsExactly(981021L);
            assertThat(task.completedOn()).isEqualTo(run==981026 ? today : null);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_review_difference WHERE month=?",Integer.class,
                    today.withDayOfMonth(1))).isEqualTo(run==981026 ? 2 : 1);
            if (run==981025) assertThat(coverage.status(today)).containsEntry("SER01","INCOMPLETE");
        }
        var wrong = coverage.reconcile(admin,"SER01",981026,today,"sample-01",Map.of("wrong","DONE"));
        assertThat(wrong.missing()).containsExactly("wrong");
        assertThat(wrong.extra()).contains("review-oa");
        assertThat(coverage.status(today)).containsEntry("SER01","INCOMPLETE");
        var missing = new ReviewCoverageController.Check("missing","SER01",today,"981026");
        var outsider = new com.prdmanage.common.CurrentUser(981021,"review-oa","核对人员",false);
        assertThatThrownBy(()->controller.check(outsider,missing)).isInstanceOf(com.prdmanage.common.ApiException.class);
        assertThat(controller.check(admin,missing).data().path("state").asText()).isEqualTo("UNKNOWN");
        java.nio.file.Files.writeString(directory.resolve("SER01-"+today+"-981026.json"),"""
            {"complete":true,"orders":{"review-oa":"DONE"}}
            """);
        var check = new ReviewCoverageController.Check("recheck","SER01",today,"981026");
        assertThat(controller.check(admin,check).data().path("state").asText()).isEqualTo("COMPLETE");
        assertThat(controller.check(admin,check).data().path("state").asText()).isEqualTo("COMPLETE");
        assertThat(coverage.status(today)).containsEntry("SER01","COMPLETE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_review_oa_fact WHERE danh='review-oa'",Integer.class)).isEqualTo(2);
        jdbc.update("""
            INSERT INTO t_presales_oa_sync_run(id,started_by,config_snapshot,status,stage,started_at,finished_at)
            VALUES(981027,981021,'{}','SUCCEEDED','DONE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
            """);
        assertThat(coverage.status(today)).containsEntry("SER01","UNKNOWN");
        assertThatThrownBy(()->coverage.reconcile(admin,"SER01",981026,today,"old",Map.of("review-oa","DONE")))
                .isInstanceOf(com.prdmanage.common.ApiException.class);
        jdbc.update("UPDATE t_presales_oa_sync_run SET status='PARTIAL_FAILED' WHERE id=981027");
        assertThat(coverage.status(today)).containsEntry("SER01","INCOMPLETE");
        jdbc.update("""
            INSERT INTO t_review_coverage(workflow_type,run_id,cutoff_date,state,baseline_ref,checked_at)
            VALUES('BSCM04',981028,?,'COMPLETE','synthetic',UTC_TIMESTAMP(3))
            """,today);
        assertThat(coverage.status(today)).containsEntry("BSCM04","COMPLETE");
        jdbc.update("""
            INSERT INTO t_oa_sync_run(id,started_by,config_snapshot,status,stage,started_at,finished_at)
            VALUES(981029,981021,'{}','FAILED','DONE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
            """);
        assertThat(coverage.status(today)).containsEntry("BSCM04","INCOMPLETE");
        jdbc.update("UPDATE t_oa_sync_run SET status='SUCCEEDED' WHERE id=981029");
        assertThat(coverage.status(today)).containsEntry("BSCM04","UNKNOWN");
    }

    @Test void lateWorkingOrdersRequireAnApplicationDateAtOrBeforeTheFrozenCutoff() {
        var cutoff = clock.businessDate().withDayOfMonth(1).minusDays(1);
        var month = cutoff.withDayOfMonth(1);
        jdbc.update("""
            INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time)
            SELECT 981121,'late-review-oa','核对人员',id,'ACTIVE',TRUE,'locked',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)
            FROM t_department WHERE dept_no='ROOT'
            """);
        jdbc.update("INSERT INTO t_review_period(month,cutoff_date,state,revision) VALUES(?,?,'FROZEN',7)",month,cutoff);
        jdbc.update("""
            INSERT INTO t_presales_oa_sync_run(id,started_by,config_snapshot,status,stage,started_at,finished_at)
            VALUES(981122,981121,'{}','SUCCEEDED','DONE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
            """);
        var rows = JsonNodeFactory.instance.arrayNode();
        var row = rows.addObject().put("NODENAME","05D工程师处理");
        facts.observe("SER01","NO-DATE",981123,981122,rows);
        row.put("SHENQRQ",cutoff.plusDays(1).toString());
        facts.observe("SER01","AFTER-CUTOFF",981124,981122,rows);
        row.put("SHENQRQ",cutoff.toString());
        facts.observe("SER01","AT-CUTOFF",981125,981122,rows);
        row.put("NODENAME","04主管分配");
        facts.observe("SER01","NOT-ASSIGNED",981126,981122,rows);
        coverage.finished("SER01",981122);
        coverage.finished("SER01",981122);
        assertThat(jdbc.queryForList("""
                SELECT f.danh FROM t_review_difference d JOIN t_review_oa_fact f ON f.id=d.fact_id
                WHERE d.month=? AND f.run_id=981122
                """,String.class,month)).containsExactly("AT-CUTOFF");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM t_review_period WHERE month=? AND state='FROZEN' AND revision=7
                """,Integer.class,month)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_review_input WHERE month=?",Integer.class,month)).isZero();
    }

    @Test void observesRepeatedFactsWithoutOverwritingChanges() {
        var rows = JsonNodeFactory.instance.arrayNode();
        var row = rows.addObject().put("NODENAME","05D工程师处理").put("SHENQRQ","2026-12-01");
        for (long batch : new long[]{81001,81002,81002}) facts.observe("SER01","DEMO-1",81001,batch,rows);
        assertThat(jdbc.queryForObject("select count(distinct fact_id) from t_review_observation where danh='DEMO-1'",Integer.class)).isOne();
        row.put("NODENAME","00结束").put("TJRQ05D","2026-12-09");
        facts.observe("SER01","DEMO-1",81001,81003,rows);
        assertThat(jdbc.queryForObject("select count(*) from t_review_observation where danh='DEMO-1'",Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("select count(*) from t_review_oa_fact where danh='DEMO-1'",Integer.class)).isEqualTo(2);
    }

    @Test void rdUsesShanghaiCreationBoundaryAndOnlyOwners() {
        jdbc.update("""
            INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time)
            SELECT 981031,'review-rd','核对人员',id,'ACTIVE',FALSE,'locked',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)
            FROM t_department WHERE dept_no='ROOT'
            """);
        jdbc.update("""
            INSERT INTO t_rd_project(id,project_no,name,manager_id,project_type,development_type,project_size,status,create_time,update_time)
            VALUES(981032,'REVIEW-RD','核对项目',981031,'SOFTWARE','ITERATION','SMALL','IN_PROGRESS',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
            """);
        String[] states = {"COMPLETED","COMPLETED","IN_PROGRESS","CANCELLED","ON_HOLD","IN_PROGRESS"};
        for(int i=0;i<states.length;i++) {
            jdbc.update("""
                INSERT INTO t_rd_task(id,project_id,task_no,name,status,planned_end_date,actual_end_date,create_time,update_time)
                VALUES(?,981032,?,'核对样本',?,?,?,?,UTC_TIMESTAMP(3))
                """,981033+i,"REVIEW-RD-"+i,states[i],i==1 ? null : "2026-12-13",i==2 ? "2026-12-13" : null,
                    i==4 ? "2026-12-15 16:00:00" : "2026-12-15 15:59:59");
            jdbc.update("INSERT INTO t_rd_task_participant(task_id,role,user_id,create_time) VALUES(?,?,981031,UTC_TIMESTAMP(3))",
                    981033+i,i==5 ? "ASSISTANT" : "OWNER");
        }
        var tasks = rd.load(LocalDate.of(2026,12,15)).stream().filter(t->"核对样本".equals(t.label())).toList();
        assertThat(tasks).extracting(t->t.state()).containsExactly("PENDING","EXCLUDED","INCLUDED","PENDING");
        assertThat(tasks.get(2).businessNo()).isEqualTo("REVIEW-RD-2");
        assertThat(tasks.get(2).overdueDays()).isEqualTo(2);
        assertThat(tasks.get(3).owners()).isEmpty();
    }

    @Test void noEvidenceDoesNotImplyZeroOrders() {
        assertThat(coverage.status(LocalDate.of(2001,1,31)).values()).hasSize(5).containsOnly("UNKNOWN");
        var baseline = Map.of("one","WORKING","two","DONE");
        assertThat(ReviewCoverageReconciler.compare(null,baseline,true)).isEqualTo("UNKNOWN");
        assertThat(ReviewCoverageReconciler.compare(baseline,baseline,false)).isEqualTo("INCOMPLETE");
        assertThat(ReviewCoverageReconciler.compare(baseline,Map.of("other","WORKING","two","DONE"),true)).isEqualTo("INCOMPLETE");
        assertThat(ReviewCoverageReconciler.compare(baseline,baseline,true)).isEqualTo("COMPLETE");
    }
}
