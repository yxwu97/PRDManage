package com.prdmanage.module.performance;

import static org.assertj.core.api.Assertions.assertThat;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
class ReviewLeaderAverageIntegrationTest extends AdjustmentPublicationFixture {
    private static final String USERS="/api/performance/reviews/2025-05/users/";

    @BeforeEach void scoringVersion() {
        db.update("UPDATE t_review_cutover SET scoring_from_month=? WHERE id=1",MONTH);
        db.update("UPDATE t_review_oa_fact SET expected_state='VALUE' WHERE run_id=9651020");
    }

    // Add to this isolated fixture's unprotected roster before calculating the new rule.
    private void add(long id,int role) {
        member(id,"mean-"+id,role,9651010);
        db.update("UPDATE t_review_sheet SET revision=4 WHERE id=? AND user_id=? AND revision=3",id,id);
    }

    private void completed(long owner,int count,String planned) {
        var batch=new ArrayList<Object[]>();
        for (int n=1;n<=count;n++) {
            String key="mean-"+owner+"-"+n;
            batch.add(new Object[]{key,owner*100+n,planned,key,"["+owner+"]"});
        }
        db.batchUpdate("""
            INSERT INTO t_review_oa_fact(workflow_type,danh,source_id,run_id,observed_at,node_name,
                plan_on,completed_at,completion_field,digest,quality,owner_ids,expected_state)
            VALUES('SER01',?,?,9651020,'2025-05-05','06任务关闭',?,'2025-05-04','TJRQ05D',?,'DONE',?,'VALUE')
            """,batch);
        db.update("""
            INSERT INTO t_review_observation SELECT workflow_type,run_id,danh,id FROM t_review_oa_fact
            WHERE run_id=9651020 AND danh LIKE ?
            ""","mean-"+owner+"-%");
    }

    private void check(long id,int revision,int expected,Map<String,Integer> inputs) throws Exception {
        String url=USERS+id;
        String version="?revision="+revision;
        JsonNode sheet=read(url+version);
        assertThat(sheet.path("ruleVersion").asText()).isEqualTo("3");
        assertThat(sheet.at("/scores/SUPPORT").asInt()).isEqualTo(expected);
        assertThat(sheet.path("memberCount").asInt()).isEqualTo(inputs.size());
        assertThat(sheet.path("total").asInt()).isEqualTo(expected+50);
        JsonNode evidence=read(url+"/lines/SUPPORT"+version);
        assertThat(evidence.required("score").asInt()).isEqualTo(expected);
        var average=evidence.required("average");
        assertThat(average.required("count").asInt()).isEqualTo(inputs.size());
        assertThat(average.required("personalScore").asInt()).isEqualTo(inputs.get(""+id));
        var observed=new TreeMap<String,Integer>();
        for (JsonNode row:average.required("participants"))
            observed.put(row.required("userId").asText(),row.required("personalScore").asInt());
        assertThat(observed).isEqualTo(inputs);
    }

    @Test void t21AverageEachRoundedPersonalScoreOnceAndTraceItsInputs() throws Exception {
        add(9651005,-101);
        add(9651006,-101);
        db.update("UPDATE t_review_oa_fact SET owner_ids='[9651002]',plan_on='2025-05-03' WHERE run_id=9651020");
        completed(Long.parseLong(MEMBER),35,"2025-05-04");
        completed(9651005,45,"2025-05-04");
        refresh(4);
        check(LEAD.id(),5,51,Map.of("9651002",49,MEMBER,52,"9651005",56,"9651006",50));
        assertThat(read(USERS+LEAD.id()+"/lines/SUPPORT?revision=5").at("/page/total").asInt()).isOne();
        assertThat(read(USERS+LEAD.id()+"/lines/RD?revision=5").at("/average/count").asInt()).isEqualTo(4);
        grant("PRESALES_SUPPORT","ALL");
        grant("ISSUE","ALL");
        authenticate(LEAD);
        assertThat(read(USERS+LEAD.id()+"/lines/SUPPORT?revision=5").path("average").isNull()).isTrue();
    }

    @Test void t14WaiveAndRestoreFortyTasksUpdatesLeaderAtTheSameRevision() throws Exception {
        db.update("UPDATE t_review_oa_fact SET owner_ids='[9007199254741602]',plan_on='2025-04-30' WHERE run_id=9651020");
        completed(Long.parseLong(MEMBER),39,"2025-05-04");
        refresh(4);
        check(LEAD.id(),5,50,Map.of("9651002",50,MEMBER,50));
        send(command("SET").put("fixedDeduction",0),200);
        check(LEAD.id(),6,52,Map.of("9651002",50,MEMBER,54));
        send(command("RESTORE"),200);
        check(LEAD.id(),7,50,Map.of("9651002",50,MEMBER,50));
    }

    @Test void t27OtherLeadsExcludedAndMemberDecisionsUpdateBothLeaders() throws Exception {
        add(9651005,-102);
        db.update("UPDATE t_review_oa_fact SET owner_ids='[9007199254741602]' WHERE run_id=9651020");
        completed(LEAD.id(),1,"2025-05-04");
        completed(9651005,1,"2025-05-03");
        refresh(4);
        check(LEAD.id(),5,49,Map.of("9651002",50,MEMBER,48));
        check(9651005,5,48,Map.of("9651005",49,MEMBER,48));
        send(command("SET").put("fixedDeduction",0),200);
        check(LEAD.id(),6,50,Map.of("9651002",50,MEMBER,50));
        check(9651005,6,49,Map.of("9651005",49,MEMBER,50));
        send(command("RESTORE"),200);
        check(LEAD.id(),7,49,Map.of("9651002",50,MEMBER,48));
        check(9651005,7,48,Map.of("9651005",49,MEMBER,48));
    }

    @ParameterizedTest @ValueSource(strings={"self_confirmation","approval"})
    void protectedLeadBlocksAChangedContributionEvenWhenMeanIsUnchanged(String column) throws Exception {
        db.update("UPDATE t_review_oa_fact SET owner_ids='[9007199254741602]' WHERE run_id=9651020");
        refresh(4);
        db.update("UPDATE t_review_sheet SET "+column+"='已确认' WHERE user_id=? AND revision=5",LEAD.id());
        check(LEAD.id(),5,49,Map.of("9651002",50,MEMBER,48));
        send(command("SET").put("fixedDeduction",1),409);
        check(LEAD.id(),5,49,Map.of("9651002",50,MEMBER,48));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_adjustment_change",Integer.class)).isZero();
    }

    @Test void developmentMemberCompletionChangesTheLeadInThatRevisionOnly() throws Exception {
        add(9651005,-104);
        db.update("""
            INSERT INTO t_rd_project(id,project_no,name,manager_id,project_type,development_type,project_size,status,create_time,update_time)
            VALUES (9651200,'AVG-PRJ','研发团队',9651005,'SOFTWARE','ITERATION','SMALL','IN_PROGRESS','2025-04-01',NOW())
            """);
        db.update("""
            INSERT INTO t_rd_task(id,project_id,task_no,name,status,planned_end_date,create_time,update_time)
            VALUES (9651201,9651200,'AVG-RD','研发任务','IN_PROGRESS','2025-05-27','2025-04-01',NOW())
            """);
        db.update("INSERT INTO t_rd_task_participant(task_id,role,user_id,create_time) VALUES(9651201,'OWNER',9651004,NOW())");
        refresh(4);
        var first=read(USERS+"9651005/lines/RD?revision=5");
        assertThat(first.at("/average/personalScore").asInt()).isEqualTo(50);
        assertThat(first.at("/average/participants/1/personalScore").asInt()).isEqualTo(48);
        assertThat(first.required("score").asInt()).isEqualTo(49);
        db.update("UPDATE t_rd_task SET status='COMPLETED',actual_end_date=planned_end_date,version=version+1 WHERE id=9651201");
        refresh(5);
        assertThat(read(USERS+"9651005/lines/RD?revision=6").required("score").asInt()).isEqualTo(50);
        assertThat(db.queryForObject("""
            SELECT l.score FROM t_review_sheet s JOIN t_review_line l ON l.sheet_id=s.id
            WHERE s.user_id=9651005 AND s.revision=5 AND l.indicator='RD'
            """,Integer.class)).isEqualTo(49);
    }

    @Test void t28NoPeersThenOneTasklessPeer() throws Exception {
        db.update("UPDATE t_review_member SET role_id=-103 WHERE user_id=?",MEMBER);
        db.update("UPDATE t_review_sheet SET role_id=-103 WHERE user_id=? AND revision=4",MEMBER);
        refresh(4);
        check(LEAD.id(),5,48,Map.of("9651002",48));
        member(9651006,"taskless",-101,9651010);
        db.update("UPDATE t_review_sheet SET revision=5 WHERE user_id=? AND revision=3",9651006);
        refresh(5);
        check(LEAD.id(),6,49,Map.of("9651002",48,"9651006",50));
    }
}
