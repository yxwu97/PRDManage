package com.prdmanage.module.performance;

import com.fasterxml.jackson.databind.node.*;
import com.prdmanage.common.*;
import com.prdmanage.module.performance.review.*;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.*;

@Transactional
@SpringBootTest(properties={"prdmanage.review.valid-tasks-from=2026-12",
    "prdmanage.review.history-grants=9641100:2026-12:FIXTURE",
    "prdmanage.review.grants=9641100:CALCULATE,9641100:EVENT,9641100:APPROVAL,9641100:SELF_CONFIRMATION"})
@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
class ReviewValidTasksIntegrationTest {
    @org.springframework.boot.test.context.TestConfiguration static class AfterMonth {
        @org.springframework.context.annotation.Bean @org.springframework.context.annotation.Primary
        BusinessClock validTasksClock() {
            return new MutableBusinessClock(java.time.Instant.parse("2026-12-31T16:00:00Z")).businessClock();
        }
    }
    static final LocalDate MONTH=LocalDate.of(2026,12,1);
    static final CurrentUser ADMIN=new CurrentUser(9641100,"valid-tasks","测试组长",true);
    @DynamicPropertySource static void isolation(DynamicPropertyRegistry props) { PerformanceIntegrationTest.isolation(props); }

    @Autowired JdbcTemplate db;
    @Autowired MonthlyReviewService reviews;
    @Autowired ReviewQueryService query;
    @Autowired ReviewFeedbackService feedback;
    @Autowired ReviewEvidenceService evidence;

    @BeforeEach void setup() {
        assertThat(db.queryForObject("SELECT DATABASE()",String.class)).isEqualTo("prdmanage_performance_it");
        db.update("""
            INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time)
            SELECT ?,?,?,id,'ACTIVE',1,'locked','2026-10-01','2026-10-01' FROM t_department WHERE dept_no='ROOT'
            """,ADMIN.id(),ADMIN.userNo(),ADMIN.displayName());
        db.update("""
            UPDATE t_review_cutover SET activation_month='2026-11-01',state='ACTIVE',
                archive_batch='test',check_summary=JSON_OBJECT('ok',true)
            """);
        db.update("""
            INSERT INTO t_review_member(month,user_id,role_id,department_id,display_name,scope_kind)
            VALUES(?,?,-102,1,'测试组长','TEAM')
            """,MONTH,ADMIN.id());
    }

    private void fact(int n,String plan,String done,String owners) {
        db.update("""
            INSERT INTO t_review_oa_fact(workflow_type,danh,source_id,run_id,observed_at,node_name,plan_on,
                completed_at,completion_field,digest,quality,owner_ids)
            VALUES('SER01',?,?,9641101,'2026-12-05','06任务关闭',?,?,'TJRQ05D','sample','DONE',?)
            ""","test-"+n,n,plan,done,owners);
    }

    private Map<?,?> line(String revision,String indicator) {
        return ((List<?>)query.sheet(ADMIN,MONTH,ADMIN.id(),revision).get("lines")).stream()
            .map(l->(Map<?,?>)l).filter(l->indicator.equals(l.get("indicator"))).findFirst().orElseThrow();
    }

    @Test void validTasksEarnBothBonusesAndMissingDatesDoNotPreventConfirmation() {
        db.update("""
            INSERT INTO t_presales_oa_sync_run(id,started_by,config_snapshot,status,stage,started_at,finished_at)
            VALUES(9641101,?,'{}','SUCCEEDED','DONE','2026-12-05','2026-12-05')
            """,ADMIN.id());
        for (int i=1;i<=35;i++) fact(i,"2026-12-04","2026-12-04","[9641100]");
        fact(36,"2026-12-01",null,"[9641100]");
        fact(37,"2026-12-02","2026-12-04","[]");
        fact(38,null,"2026-12-04","[9641100]");
        db.update("INSERT INTO t_review_observation SELECT workflow_type,run_id,danh,id FROM t_review_oa_fact WHERE run_id=9641101");
        assertThat(reviews.calculate(ADMIN,MONTH,Map.of("requestId","calc")).path("state").asText()).isEqualTo("READY");
        var support=line("1","SUPPORT");
        assertThat(support.get("score").toString()).isEqualTo("56.00");
        assertThat(support.get("reason").toString()).contains("SER01","缺完成日期","未核实");
        assertThat(support.get("actual").toString()).contains("完成 35，未完成 0");
        var page=(Map<?,?>)query.list(ADMIN,MONTH,null,null,1,10);
        assertThat(page.get("oaWarnings").toString()).contains("负责人未核实 1 条","缺完成日期 1 条","缺计划日 1 条");
        assertThat(query.sheet(ADMIN,MONTH,ADMIN.id(),"1").get("total").toString()).isEqualTo("106.00");
        var signature=JsonNodeFactory.instance.objectNode().put("revision","1").put("version","0")
            .put("requestId","signature").put("selfConfirmation","本人确认");
        feedback.save(ADMIN,MONTH,ADMIN.id(),signature);
        var approval=JsonNodeFactory.instance.objectNode().put("revision","1").put("version","1")
            .put("requestId","approval").put("approval","批准");
        feedback.save(ADMIN,MONTH,ADMIN.id(),approval);
        assertThat(query.sheet(ADMIN,MONTH,ADMIN.id(),"1")).containsEntry("approval","批准");
        assertThatThrownBy(()->reviews.events(ADMIN,MONTH,ADMIN.id(),zero("1").put("version","2")))
            .isInstanceOf(ApiException.class);
    }

    private ObjectNode zero(String revision) {
        var command=JsonNodeFactory.instance.objectNode().put("requestId","zero-"+revision)
            .put("revision",revision).put("version","0").put("indicator","STANDARD").put("confirmedZero",true);
        command.putArray("events");
        return command;
    }

    @Test void priorVersionIsPreservedAndManualChangesReplaceDefaults() {
        db.update("INSERT INTO t_review_period(month,cutoff_date,revision,rule_version) VALUES(?, ?, 6,'1')",MONTH,MONTH);
        db.update("INSERT INTO t_review_sheet(month,user_id,role_id,revision,state) VALUES(?,?,-102,6,'PENDING')",MONTH,ADMIN.id());
        reviews.calculate(ADMIN,MONTH,Map.of("requestId","renew","revision","6"));
        assertThat(db.queryForList("SELECT rule_version FROM t_review_sheet WHERE month=? ORDER BY revision",String.class,MONTH))
            .containsExactly("1","2");
        assertThat(query.sheet(ADMIN,MONTH,ADMIN.id(),"7").get("total").toString()).isEqualTo("100.00");
        for (var item:Map.of("STANDARD","10.00","TRAINING","5.00","MANAGEMENT","5.00","CUSTOMER","10.00","PROPOSAL","0.00").entrySet()) {
            var l=line("7",item.getKey());
            assertThat(l.get("score").toString()).isEqualTo(item.getValue());
            assertThat(l.get("actual")).isEqualTo("默认计分");
        }
        var initial=(ReviewEvidenceService.Evidence)evidence.evidence(ADMIN,MONTH,ADMIN.id(),"STANDARD","7",1,10);
        assertThat(initial.confirmedZero()).isFalse();
        var manual=zero("7").put("confirmedZero",false);
        manual.withArray("events").addObject().put("eventKey","event-1").put("kind","VIOLATION")
            .put("quantity",2).put("provider","研发中心").put("evidenceRef","example");
        reviews.events(ADMIN,MONTH,ADMIN.id(),manual);
        assertThat(line("8","STANDARD").get("score").toString()).isEqualTo("4.00");
        assertThat(query.sheet(ADMIN,MONTH,ADMIN.id(),"8").get("total").toString()).isEqualTo("94.00");
        var clear=zero("8").put("auditVersion",2);
        clear.putArray("removalReasons").addObject().put("eventKey","event-1").put("reason","复核撤销误报");
        reviews.events(ADMIN,MONTH,ADMIN.id(),clear);
        assertThat(line("9","STANDARD").get("actual")).isEqualTo("已核实为零次");
        assertThat(query.sheet(ADMIN,MONTH,ADMIN.id(),"9").get("total").toString()).isEqualTo("100.00");
    }

    @Test void overdueValidOrderDeductsEvenWithIncompleteCoverage() {
        db.update("""
            INSERT INTO t_presales_oa_sync_run(id,started_by,config_snapshot,status,stage,started_at,finished_at)
            VALUES(9641101,?,'{}','SUCCEEDED','DONE','2026-12-05','2026-12-05')
            """,ADMIN.id());
        fact(1,"2026-12-01","2026-12-04","[9641100]");
        fact(2,"2026-12-02",null,"[9641100]");
        db.update("INSERT INTO t_review_observation SELECT workflow_type,run_id,danh,id FROM t_review_oa_fact WHERE run_id=9641101");
        reviews.calculate(ADMIN,MONTH,Map.of("requestId","late"));
        assertThat(line("1","SUPPORT").get("score").toString()).isEqualTo("48.50");
    }
}
