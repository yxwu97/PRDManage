package com.prdmanage.module.performance;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
class ReviewAdjustmentWriteIntegrationTest extends AdjustmentPublicationFixture {
    @Test void transferredMemberCannotBeChangedViaOldDutyEvenWithIndependentReadRights() throws Exception {
        authenticate(LEAD);
        var original=command("SET").put("fixedDeduction",0);
        send(original,200);
        pendingTransfer();
        assertThat(read(BASE+"/people?userId="+MEMBER).at("/items/0/actions").size()).isZero();
        send(original,403);
        send(command("RESTORE"),403);
        authenticate(ADMIN);
        send(command("RESTORE"),409);
    }
    @Test void assignmentChangesCannotTransferOrEraseAnIndividualDecision() throws Exception {
        var receipt=send(command("SET").put("fixedDeduction",1),200);
        db.update("UPDATE t_review_oa_fact SET completed_at='2025-05-07' WHERE run_id=9651020");
        refresh(5);
        assertThat(amounts(6)).containsExactly("3.00","3.00","1.00");
        db.update("UPDATE t_review_oa_fact SET completed_at='2025-05-04',plan_on='2025-05-03' WHERE run_id=9651020");
        refresh(6);
        assertThat(amounts(7)).containsExactly("0.50","0.50","0.50");
        String lookup="?userId="+MEMBER+"&indicator=SUPPORT&changeId="+receipt.path("changeId").asText();
        var current=read(BASE+"/detail"+lookup+"&revision=7");
        assertThat(current.path("originalDeduction").decimalValue()).isEqualByComparingTo("0.5");
        assertThat(current.path("fixedDeduction").asInt()).isOne();
        assertThat(current.path("effectiveDeduction").decimalValue()).isEqualByComparingTo("0.5");
        assertThat(current.path("fromRevision").asText()).isEqualTo("4");
        assertThat(current.path("toRevision").asText()).isEqualTo("5");
        assertThat(current.path("origin").asText()).isEqualTo("LIST");
        assertThat(current.at("/beforeValue/originalDeduction").decimalValue()).isEqualByComparingTo("1.5");
        assertThat(current.at("/beforeValue/effectiveDeduction").decimalValue()).isEqualByComparingTo("1.5");
        assertThat(current.at("/afterValue/fixedDeduction").asInt()).isOne();
        assertThat(current.at("/afterValue/effectiveDeduction").asInt()).isOne();
        db.update("UPDATE t_review_oa_fact SET plan_on='2025-05-01',owner_ids='[9651004]' WHERE run_id=9651020");
        refresh(7);
        assertThat(amounts(8)).containsExactly("1.50");
        var original=read(BASE+"/history"+lookup+"&revision=8").at("/items/0");
        assertThat(original.path("businessNo").asText()).isEqualTo("adj-shared");
        assertThat(read(BASE+"/history?userId="+MEMBER+"&indicator=SUPPORT&sourceType=SER01&sourceKey=adj-shared&revision=8")
            .at("/items/0")).isEqualTo(original);
        assertThat(original.path("plannedOn").asText()).isEqualTo("2025-05-01");
        assertThat(original.path("completedOn").asText()).isEqualTo("2025-05-04");
        assertThat(original.path("overdueStart").asText()).isEqualTo("2025-05-02");
        assertThat(original.path("overdueEnd").asText()).isEqualTo("2025-05-04");
        assertThat(original.path("overdueDays").asInt()).isEqualTo(3);
        db.update("UPDATE t_review_oa_fact SET owner_ids='[9007199254741602]' WHERE run_id=9651020");
        refresh(8);
        assertThat(amounts(9)).containsExactly("1.50","1.00");
        assertThat(read(BASE+"/history"+lookup+"&revision=9").at("/items/0")).isEqualTo(original);
    }

    @Test void sharedDevelopmentTaskReconcilesEveryRevisionWithoutSupportBonus() throws Exception {
        db.update("""
            INSERT INTO t_rd_project(id,project_no,name,manager_id,project_type,development_type,project_size,status,create_time,update_time)
            VALUES (9651200,'ADJ-PRJ','共享研发',9651002,'SOFTWARE','ITERATION','SMALL','IN_PROGRESS','2025-04-01',NOW())
            """);
        db.update("""
            INSERT INTO t_rd_task(id,project_id,task_no,name,status,planned_end_date,actual_end_date,create_time,update_time)
            VALUES (9651201,9651200,'ADJ-RD','跨月研发','COMPLETED','2025-04-30','2025-05-02','2025-04-01',NOW())
            """);
        db.update("""
            INSERT INTO t_rd_task_participant(task_id,role,user_id,create_time)
            VALUES (9651201,'OWNER',9007199254741602,NOW()),(9651201,'OWNER',9651004,NOW())
            """);
        refresh(4);
        var before=checkDevelopment(5,1);
        var waived=send(command("SET").put("indicator","RD").put("inputId",before).put("fixedDeduction",0),200);
        assertThat(waived.path("revision").asText()).isEqualTo("6");
        var after=checkDevelopment(6,0);
        var restored=send(command("RESTORE").put("indicator","RD").put("inputId",after),200);
        assertThat(restored.path("revision").asText()).isEqualTo("7");
        checkDevelopment(7,1);
        for (int revision=7;revision<10;revision++) {
            refresh(revision);
            checkDevelopment(revision+1,1);
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_adjustment_change WHERE indicator='RD'",Integer.class)).isEqualTo(2);
    }

    private String checkDevelopment(int revision,int deduction) throws Exception {
        String users="/api/performance/reviews/2025-05/users/";
        String version="?revision="+revision;
        var listing=read(BASE+version+"&userId="+MEMBER+"&indicator=RD");
        assertThat(listing.path("revision").asText()).isEqualTo(""+revision);
        assertThat(listing.at("/page/total").asInt()).isOne();
        var row=listing.at("/page/items/0");
        var sheet=read(users+MEMBER+version);
        var evidence=read(users+MEMBER+"/lines/RD"+version);
        assertThat(sheet.path("revision").asText()).isEqualTo(""+revision);
        assertThat(evidence.at("/page/total").asInt()).isOne();
        for (var item:List.of(row,evidence.at("/page/items/0"))) {
            assertThat(item.path("sourceKey").asText()).isEqualTo("9651201");
            assertThat(item.path("overdueDays").asInt()).isEqualTo(2);
            assertThat(item.required("originalDeduction").asDouble()).isEqualTo(1);
            assertThat(item.required("effectiveDeduction").asDouble()).isEqualTo(deduction);
        }
        assertThat(evidence.path("score").asDouble()).isEqualTo(20-deduction);
        assertThat(sheet.at("/scores/RD").asDouble()).isEqualTo(20-deduction);
        assertThat(sheet.at("/scores/SUPPORT").asDouble()).isEqualTo(48.5);
        assertThat(sheet.path("total").asDouble()).isEqualTo(98.5-deduction);
        for (var id:List.of("9651002","9651004")) {
            var other=read(users+id+version);
            assertThat(other.at("/scores/RD").asDouble()).isEqualTo(id.equals("9651002")?19:49);
            assertThat(other.path("total").asDouble()).isEqualTo(97.5);
        }
        return row.required("inputId").asText();
    }

    @ParameterizedTest
    @ValueSource(strings={MEMBER,"9651004"})
    void leaderCannotUpgradeOrRefreshAnotherPersonThroughOldGroupPost(String target) throws Exception {
        if (!target.equals(MEMBER)) {
            db.update("UPDATE t_review_assignment SET role_id=-104 WHERE user_id=?",LEAD.id());
            db.update("UPDATE t_user SET department_id=9651011 WHERE id=?",target);
        }
        authenticate(LEAD);
        var body=json.createObjectNode().put("indicator","STANDARD").put("confirmedZero",true)
            .put("requestId","leader").put("version","0").put("revision","4");
        body.putArray("events");
        db.update("UPDATE t_review_period SET rule_version='1' WHERE month=?",MONTH);
        assertThat(postGroup(target,body,409)).contains("联系有核算权限的人员");
        db.update("UPDATE t_review_period SET rule_version='2' WHERE month=?",MONTH);
        db.update("UPDATE t_review_oa_fact SET owner_ids='[9651004]' WHERE run_id=9651020");
        assertThat(postGroup(target,body.put("requestId","leader-next"),409))
            .contains("联系有核算权限的人员").doesNotContain("adj-shared","9651002","9651004",MEMBER);
        assertThat(db.queryForObject("SELECT revision FROM t_review_period WHERE month=?",Integer.class,MONTH)).isEqualTo(4);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_adjustment_change",Integer.class)).isZero();
    }

    @Test void adminUpgradeAffectingSignedPersonIsRefusedByBothEntrances() throws Exception {
        db.update("UPDATE t_review_period SET rule_version='1' WHERE month=?",MONTH);
        db.update("UPDATE t_review_sheet SET rule_version='1',approval='已批准' WHERE revision=4 AND user_id=9651002");
        send(command("SET").put("fixedDeduction",0),409);
        var body=json.createObjectNode().put("indicator","STANDARD").put("confirmedZero",true)
            .put("requestId","signed-upgrade").put("version","0").put("revision","4");
        body.putArray("events");
        postGroup(MEMBER,body,409);
    }

    private String postGroup(String user,ObjectNode body,int status) throws Exception {
        var response=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
            "/api/performance/reviews/2025-05/users/"+user+"/events").contentType("application/json")
            .content(body.toString())).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().is(status))
            .andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray()).path("message").asText();
    }

    private List<String> amounts(int revision) {
        return db.queryForList("""
            SELECT t.effective_deduction FROM t_review_sheet s JOIN t_review_task t ON s.id=t.sheet_id
            WHERE s.month=? AND s.revision=? ORDER BY s.user_id
            """,String.class,MONTH,revision);
    }

    @Test void anomalousDatesContinueOnlyAnUnclearedBaselineAndNeverReviveTheOldEstimate() throws Exception {
        db.update("UPDATE t_review_cutover SET expected_from_month=? WHERE id=1",MONTH);
        dateVersion(4,"VALUE","2025-05-02");
        assertThat(amounts(5)).containsOnly("1.00");
        send(command("SET").put("fixedDeduction",0.5),200);
        dateVersion(6,"INVALID","2025-05-02");
        assertThat(amounts(7)).containsExactly("1.00","1.00","0.50");
        assertThat(read("/api/performance/reviews/2025-05/users/"+MEMBER+"/lines/SUPPORT?revision=7")
                .at("/page/items/0/reason").asText()).contains("沿用最近可信");
        dateVersion(7,"CLEARED",null);
        assertThat(amounts(8)).containsOnly("0.00");
        dateVersion(8,"INVALID",null);
        assertThat(read("/api/performance/reviews/2025-05/users/"+MEMBER+"/lines/SUPPORT?revision=9")
                .at("/page/items/0/reason").asText()).contains("来源字段冲突");
        dateVersion(9,"VALUE","2025-05-02");
        assertThat(amounts(10)).containsExactly("1.00","1.00","0.50");
    }

    @Test void clearedDateTemporarilyDetachesOnlyTheCurrentDecision() throws Exception {
        send(command("SET").put("fixedDeduction",1),200);
        var stale=command("RESTORE");
        db.update("UPDATE t_review_cutover SET expected_from_month=? WHERE id=1",MONTH);
        refresh(5); // pre-migration plan is no longer credible
        assertThat(amounts(6)).containsOnly("0.00");
        assertThat(db.queryForObject("""
            SELECT COUNT(*) FROM t_review_task t JOIN t_review_sheet s ON t.sheet_id=s.id
            WHERE s.month=? AND s.revision=6 AND t.adjustment_change_id IS NOT NULL
            """,Integer.class,MONTH)).isZero();
        assertThat(read(BASE+"?revision=6&indicator=SUPPORT&userId="+MEMBER).at("/page/total").asInt(-1)).isZero();
        send(stale,409);
        dateVersion(6,"VALUE","2025-05-03");
        assertThat(amounts(7)).containsOnly("0.50");
        dateVersion(7,"INVALID","2025-05-01");
        assertThat(amounts(8)).containsExactly("1.50","1.50","1.00");
        send(command("RESTORE"),200);
        dateVersion(9,"CLEARED",null);
        dateVersion(10,"VALUE","2025-05-01");
        assertThat(amounts(11)).containsOnly("1.50");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_adjustment_change",Integer.class)).isEqualTo(2);
        assertThat(amounts(5)).containsExactly("1.50","1.50","1.00");
    }

    private void dateVersion(int revision,String state,String plan) {
        long run=9651020L+revision;
        db.update("""
            INSERT INTO t_presales_oa_sync_run(id,started_by,config_snapshot,status,stage,started_at,finished_at)
            VALUES(?,9651001,'{}','SUCCEEDED','DONE','2025-05-05','2025-05-05')
            """,run);
        db.update("""
            INSERT INTO t_review_oa_fact(workflow_type,danh,source_id,run_id,observed_at,node_name,plan_on,expected_state,
                completed_at,completion_field,digest,quality,owner_ids)
            SELECT workflow_type,danh,source_id,?,observed_at,node_name,?,?,completed_at,completion_field,?,quality,owner_ids
            FROM t_review_oa_fact WHERE run_id=9651020
            """,run,plan,state,"date-"+run);
        db.update("INSERT INTO t_review_observation SELECT workflow_type,run_id,danh,id FROM t_review_oa_fact WHERE run_id=?",run);
        refresh(revision);
    }

    @Test void onlyTargetChangesAndDecisionSurvivesThreeCalculations() throws Exception {
        assertThat(amounts(4)).containsExactly("1.50","1.50","1.50");
        db.update("UPDATE t_review_sheet SET self_confirmation='已签' WHERE revision=4 AND user_id=9651002");
        send(command("SET").put("fixedDeduction",0),200);
        for (int revision=5;revision<=7;revision++) refresh(revision);
        assertThat(amounts(8)).containsExactly("1.50","1.50","0.00");
        assertThat(amounts(4)).containsExactly("1.50","1.50","1.50");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_adjustment_change",Integer.class)).isOne();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_oa_fact WHERE run_id=9651020",Integer.class)).isOne();
        send(command("RESTORE"),200);
        assertThat(amounts(9)).isEqualTo(amounts(4));
    }

    @Test void listNeverUpgradesRuleOrRefreshesAnotherSource() throws Exception {
        db.update("UPDATE t_review_period SET rule_version='1' WHERE month=?",MONTH);
        var set=command("SET").put("fixedDeduction",0);
        send(set,409);
        db.update("UPDATE t_review_period SET rule_version='2' WHERE month=?",MONTH);
        db.update("UPDATE t_review_oa_fact SET owner_ids='[9651004]' WHERE run_id=9651020");
        send(set.put("requestId","stale"),409);
        assertThat(amounts(5)).isEmpty();
    }

    @Test void leaderCannotAlterSelfOrOtherGroupAndMayLoseRightsOnReplay() throws Exception {
        grant("PRESALES_SUPPORT","ALL");
        grant("ISSUE","ALL");
        authenticate(LEAD);
        ObjectNode set=command("SET").put("fixedDeduction",0);
        send(set.deepCopy().put("userId","9651002"),403);
        send(set.deepCopy().put("userId","9651004"),404);
        send(set,200);
        db.update("UPDATE t_review_assignment SET role_id=-101 WHERE user_id=9651002");
        send(set,403);
    }
}
