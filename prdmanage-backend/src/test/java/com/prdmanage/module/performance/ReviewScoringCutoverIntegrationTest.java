package com.prdmanage.module.performance;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.module.performance.review.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.time.LocalDate;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties={"prdmanage.review.grants=9651001:CALCULATE,9651001:FREEZE",
        "prdmanage.review.history-grants=9651001:2025-05:TEST-74,9651002:2025-04:OTHER"})
@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
class ReviewScoringCutoverIntegrationTest extends ReviewAdjustmentFixture {
    static final LocalDate OLD=LocalDate.of(2025,4,1), MONTH=LocalDate.of(2025,6,1);
    @TestConfiguration static class TestTime {
        @Bean @Primary Clock scoringClock() { return new Clock(); }
    }
    static class Clock extends BusinessClock {
        LocalDate today=MONTH.plusDays(29);
        @Override public LocalDate businessDate() { return today; }
    }
    @Autowired Clock clock;
    @Autowired MonthlyReviewService monthly;
    @Autowired ReviewPeriodMapper periods;
    @Autowired ReviewRefreshService refresh;
    @Autowired ReviewFreezeService freeze;
    @Autowired ReviewRefreshMapper attempts;
    static final LocalDate MAY=MONTH.minusMonths(1);

    @Test void historicalRecalculationRequiresSeparateActorAndMonthApproval() throws Exception {
        monthly.calculate(ADMIN,OLD,Map.of("requestId","initial"));
        var prior=periods.find(OLD).orElseThrow();
        var before=lines(OLD,1);
        mvc.perform(post("/api/performance/reviews/2025-04/calculate").contentType("application/json")
            .content("""
                {"revision":"1","requestId":"retry-old","approval":"TEST-74","historyGrants":"9651001:2025-04:OTHER"}
                """)).andExpect(status().isForbidden());
        assertThat(periods.find(OLD).orElseThrow()).isEqualTo(prior);
        assertThat(lines(OLD,1)).isEqualTo(before);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_sheet WHERE month=? AND revision>1",Integer.class,OLD)).isZero();
    }

    private Map<String,String> recalc() {
        return Map.of("requestId","history-may","revision","3");
    }

    @Test void separateApprovalIsAuditedOnceAndDoesNotGrantCalculate() {
        var reply=monthly.calculate(ADMIN,MAY,recalc());
        assertThat(reply.path("revision").asInt()).isEqualTo(4);
        assertThat(monthly.calculate(ADMIN,MAY,recalc())).isEqualTo(reply);
        assertThat(db.queryForList("""
            SELECT change_summary->>'$.approval' FROM t_operation_log
            WHERE actor_id=9651001 AND action='RECALCULATE_HISTORY'
              AND change_summary->>'$.month'='2025-05' AND change_summary->>'$.revision'='4'
            """,String.class)).containsExactly("TEST-74");
        assertThatThrownBy(()->monthly.calculate(LEAD,OLD,Map.of("requestId","no-calculate")))
            .isInstanceOf(com.prdmanage.common.ApiException.class).hasMessageContaining("无此月表操作权限");
    }

    @ParameterizedTest @ValueSource(strings={"self_confirmation","approval","frozen"})
    void historyGrantCannotOverrideProtection(String protection) {
        if (protection.equals("frozen")) db.update("UPDATE t_review_period SET state='FROZEN' WHERE month=?",MAY);
        else db.update("UPDATE t_review_sheet SET "+protection+"='确认' WHERE month=?",MAY);
        db.update("UPDATE t_review_cutover SET scoring_from_month=? WHERE id=1",MAY);
        var prior=periods.find(MAY).orElseThrow();
        assertThatThrownBy(()->monthly.calculate(ADMIN,MAY,recalc()))
            .isInstanceOf(com.prdmanage.common.ApiException.class).hasMessageContaining("frozen".equals(protection)?"冻结":"签字");
        assertThat(periods.find(MAY).orElseThrow()).isEqualTo(prior);
    }

    private void historicalSheets() {
        db.update("UPDATE t_review_cutover SET rule_version='2' WHERE id=1");
        db.update("""
            INSERT INTO t_review_member(month,user_id,role_id,department_id,display_name,scope_kind)
            SELECT ?,user_id,role_id,department_id,display_name,scope_kind FROM t_review_member
            WHERE month=? AND user_id IN (9651002,9007199254741602)
            """,OLD,MAY);
        monthly.calculate(ADMIN,OLD,Map.of("requestId","history-initial"));
    }

    private String historyEvents(boolean legacy) {
        var command=json.createObjectNode().put("revision","1").put("version","0")
            .put("requestId","historical-event").put("indicator","STANDARD").put("confirmedZero",false);
        var event=command.putArray("events").addObject().put("kind","VIOLATION").put("quantity",1)
            .put("provider","研发中心").put("evidenceRef","样本").put("eventKey","sample");
        if (!legacy) {
            event.put("description","核对历史事项");
            command.put("auditVersion",2).putArray("removalReasons");
        }
        return command.toString();
    }

    private static final String EVENTS="/api/performance/reviews/2025-04/users/9651002/events";

    @ParameterizedTest @ValueSource(strings={"rule","source","missing"})
    void historicalSheetCannotRefreshChangedInputs(String reason) throws Exception {
        historicalSheets();
        switch (reason) {
            case "rule" -> db.update("UPDATE t_review_cutover SET scoring_from_month=? WHERE id=1",OLD);
            case "missing" -> db.update("UPDATE t_review_period SET source_watermarks=JSON_OBJECT() WHERE month=?",OLD);
            case "source" -> {
                db.update("""
                    INSERT INTO t_rd_project(id,project_no,name,manager_id,project_type,development_type,project_size,status,create_time,update_time)
                    VALUES(9651200,'HIS','历史项目',9651002,'SOFTWARE','ITERATION','SMALL','IN_PROGRESS','2025-04-01',NOW())
                    """);
                db.update("""
                    INSERT INTO t_rd_task(id,project_id,task_no,name,status,planned_end_date,actual_end_date,create_time,update_time)
                    VALUES(9651201,9651200,'HIST','其他人逾期','COMPLETED','2025-04-02','2025-04-11','2025-04-01',NOW())
                    """);
                db.update("INSERT INTO t_rd_task_participant(task_id,role,user_id,create_time) VALUES(9651201,'OWNER',?,NOW())",
                        Long.parseLong(MEMBER));
            }
        }
        var period=periods.find(OLD).orElseThrow();
        var before=lines(OLD,1);
        var response=mvc.perform(post(EVENTS).contentType("application/json").content(historyEvents(!reason.equals("rule"))))
            .andExpect(status().isConflict()).andReturn().getResponse();
        assertThat(json.readTree(response.getContentAsByteArray()).toString()).contains("另行授权");
        assertThat(periods.find(OLD).orElseThrow()).isEqualTo(period);
        assertThat(lines(OLD,1)).isEqualTo(before);
        assertThat(db.queryForObject("""
            SELECT (SELECT COUNT(*) FROM t_review_sheet WHERE month=? AND revision>1)
                + (SELECT COUNT(*) FROM t_review_adjustment_change WHERE month=?)
                + (SELECT COUNT(*) FROM t_review_event e JOIN t_review_sheet s ON s.id=e.sheet_id WHERE s.month=?)
            """,Integer.class,OLD,OLD,OLD)).isZero();
    }

    @ParameterizedTest @ValueSource(booleans={true,false})
    void matchingHistoryAllowsScopedManualEditsWithoutRecalculationGrant(boolean legacy) throws Exception {
        historicalSheets();
        var before=periods.find(OLD).orElseThrow();
        mvc.perform(post(EVENTS).contentType("application/json").content(historyEvents(legacy))).andExpect(status().isOk());
        var after=periods.find(OLD).orElseThrow();
        assertThat(after.revision()).isEqualTo(2);
        assertThat(after.sourceWatermarks()).isEqualTo(before.sourceWatermarks());
        assertThat(db.queryForList("""
            SELECT n.user_id FROM t_review_sheet n JOIN t_review_sheet o ON o.month=n.month AND o.user_id=n.user_id
            WHERE n.month=? AND o.revision=1 AND n.revision=2 AND NOT (o.total <=> n.total)
            """,Long.class,OLD)).containsExactly(LEAD.id());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_adjustment_change WHERE month=?",Integer.class,OLD)).isOne();
    }

    private Object lines(LocalDate month,int revision) {
        return db.queryForList("""
            SELECT s.user_id,s.total,s.rule_version,s.state,s.self_confirmation,s.approval,
                l.indicator,l.rule_text,l.actual,l.score,l.bonus,l.deduction
            FROM t_review_sheet s JOIN t_review_line l ON s.id=l.sheet_id
            WHERE month=? AND revision=? ORDER BY s.user_id,l.ordinal
            """,month,revision);
    }

    @Test void T29AndT34FrozenHistoryAndAutomaticManualParity() throws Exception {
        clock.today=MONTH.plusDays(29);
        db.update("UPDATE t_review_cutover SET rule_version='2' WHERE id=1");
        db.update("""
            INSERT INTO t_review_member(month,user_id,role_id,department_id,display_name,scope_kind)
            VALUES(?,9651002,-102,9651011,'历史样本','PERSONAL')
            """,OLD);
        monthly.calculate(ADMIN,OLD,Map.of("requestId","old-calc"));
        db.update("UPDATE t_review_sheet SET self_confirmation='已签',approval='已批' WHERE month=?",OLD);
        freeze.freeze(ADMIN,OLD,Map.of("requestId","old-freeze","revision","1","version","1"));
        var frozen=lines(OLD,1);
        var oldUrl="/api/performance/reviews/2025-04/users/9651002?revision=1";
        var old=read(oldUrl);
        assertThat(old.required("ruleVersion").asText()).isEqualTo("2");
        db.update("UPDATE t_review_cutover SET scoring_from_month=? WHERE id=1",MONTH);
        db.update("""
            INSERT INTO t_presales_oa_sync_run(id,started_by,config_snapshot,status,stage,started_at,finished_at)
            VALUES(9651020,9651001,'{}','SUCCEEDED','DONE','2025-06-05','2025-06-05')
            """);
        db.update("""
            INSERT INTO t_review_oa_fact(workflow_type,danh,source_id,run_id,observed_at,node_name,plan_on,
                completed_at,completion_field,digest,quality,owner_ids)
            VALUES('SER01','pending',9651040,9651020,'2025-06-05',NULL,NULL,NULL,'TJRQ05D','pending','CONFLICT','[9651002]'),
                ('SER01','missing',9651041,9651020,'2025-06-05','06任务关闭',NULL,'2025-06-02','TJRQ05D','missing','DONE','[9651002]')
            """);
        db.update("INSERT INTO t_review_observation SELECT workflow_type,run_id,danh,id FROM t_review_oa_fact WHERE run_id=9651020");
        assertThat(refresh.check()).isTrue();
        var period=periods.find(MONTH).orElseThrow();
        assertThat(period.ruleVersion()).isEqualTo("3");
        assertThat(period.state()).isEqualTo("READY");
        assertThat(db.queryForObject("SELECT total FROM t_review_sheet WHERE month=? AND user_id=9651002",
                Integer.class,MONTH)).isEqualTo(100);
        assertThat(db.queryForList("SELECT state FROM t_review_input WHERE month=? AND revision=1 ORDER BY source_key",
                String.class,MONTH)).containsExactly("INCLUDED","PENDING");
        assertThat(db.queryForObject("SELECT reason FROM t_review_input WHERE month=? AND source_key='missing'",
                String.class,MONTH)).contains("缺预计完成日期");
        var auto=lines(MONTH,1);
        monthly.calculate(ADMIN,MONTH,Map.of("requestId","manual-v3","revision","1"));
        assertThat(lines(MONTH,2)).isEqualTo(auto);
        assertThat(refresh.check()).isFalse();
        assertThat(lines(OLD,1)).isEqualTo(frozen);
        var after=read(oldUrl);
        assertThat(after.get("lines")).isEqualTo(old.required("lines"));
        assertThat(after.required("total")).isEqualTo(old.required("total"));
        clock.today=MONTH.plusMonths(1);
        try {
            var latest=periods.find(MONTH).orElseThrow();
            assertThat(freeze.freeze(ADMIN,MONTH,Map.of("requestId","freeze-v3","revision","2",
                    "version",String.valueOf(latest.version()))).path("periodState").asText()).isEqualTo("FROZEN");
        } finally { clock.today=MONTH.plusDays(29); }
    }

    @Test void signedVersionDoesNotUpgrade() {
        assertThat(refresh.check()).isTrue();
        var original=periods.find(MONTH).orElseThrow();
        db.update("UPDATE t_review_sheet SET self_confirmation='已签' WHERE month=?",MONTH);
        db.update("UPDATE t_review_cutover SET scoring_from_month=? WHERE id=1",MONTH);
        assertThat(refresh.check()).isFalse();
        assertThat(attempts.find(MONTH).reasonCode()).isEqualTo("RULE_PROTECTED");
        assertThat(periods.find(MONTH).orElseThrow()).isEqualTo(original);
    }

    @Test void T26HoldAndMissingPlanThroughActualRdSource() {
        db.update("UPDATE t_review_cutover SET scoring_from_month=? WHERE id=1",MONTH);
        db.update("""
            INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
            VALUES(?,?,-101,1,9651001,NOW())
            """,Long.parseLong(MEMBER),MONTH);
        db.update("""
            INSERT INTO t_rd_project(id,project_no,name,manager_id,project_type,development_type,project_size,status,create_time,update_time)
            VALUES(9651200,'V3P','验收项目',9651002,'SOFTWARE','ITERATION','SMALL','IN_PROGRESS','2025-04-01',NOW())
            """);
        db.update("""
            INSERT INTO t_rd_task(id,project_id,task_no,name,status,planned_end_date,actual_end_date,create_time,update_time)
            VALUES (9651201,9651200,'V3A','暂停任务','ON_HOLD','2025-06-26',NULL,'2025-05-01',NOW()),
                   (9651202,9651200,'V3B','无计划任务','COMPLETED',NULL,'2025-06-01','2025-05-01',NOW())
            """);
        db.update("""
            INSERT INTO t_rd_task_participant(task_id,role,user_id,create_time)
            VALUES(9651201,'OWNER',9651002,NOW()),(9651201,'OWNER',?,NOW()),(9651202,'OWNER',9651002,NOW())
            """,Long.parseLong(MEMBER));
        for (int revision=1;revision<=2;revision++) {
            if (revision==2) db.update("UPDATE t_rd_task SET status='COMPLETED',actual_end_date='2025-06-30',version=version+1 WHERE id=9651201");
            assertThat(refresh.check()).isTrue();
            assertThat(db.queryForList("""
                SELECT t.effective_deduction FROM t_review_task t JOIN t_review_input i ON i.id=t.input_id
                WHERE i.month=? AND i.revision=? AND i.source_key='9651201' AND i.overdue_days=4
                """,Integer.class,MONTH,revision)).containsExactly(2,2);
            assertThat(db.queryForObject("""
                SELECT reason FROM t_review_input WHERE month=? AND revision=? AND source_key='9651202'
                  AND state='INCLUDED' AND overdue_days=0 AND completed_on IS NOT NULL
                """,String.class,MONTH,revision)).contains("缺计划日");
        }
    }
}
