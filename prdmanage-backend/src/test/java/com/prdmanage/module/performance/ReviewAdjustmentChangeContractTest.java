package com.prdmanage.module.performance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.module.performance.review.MonthlyReviewService;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties={"prdmanage.review.history-grants=9651001:2025-05:FIXTURE",
    "prdmanage.review.valid-tasks-from=2025-05",
    "prdmanage.review.grants=9651001:CALCULATE,9651002:EVENT,9651002:CALCULATE"})
abstract class AdjustmentPublicationFixture extends ReviewAdjustmentFixture {
    static final LocalDate MONTH=LocalDate.of(2025,5,1);
    @Autowired MonthlyReviewService monthly;

    @BeforeEach void calculate() {
        db.update("""
            INSERT INTO t_presales_oa_sync_run(id,started_by,config_snapshot,status,stage,started_at,finished_at)
            VALUES(9651020,9651001,'{}','SUCCEEDED','DONE','2025-05-05','2025-05-05')
            """);
        db.update("""
            INSERT INTO t_review_oa_fact(workflow_type,danh,source_id,run_id,observed_at,node_name,plan_on,
                completed_at,completion_field,digest,quality,owner_ids)
            VALUES('SER01','adj-shared',9651040,9651020,'2025-05-05','06任务关闭','2025-05-01',
                   '2025-05-04','TJRQ05D','sample','DONE','[9007199254741602,9651002,9651004]')
            """);
        db.update("INSERT INTO t_review_observation SELECT workflow_type,run_id,danh,id FROM t_review_oa_fact WHERE run_id=9651020");
        refresh(3);
    }

    void refresh(int revision) {
        monthly.calculate(ADMIN,MONTH,Map.of("requestId","calculate-"+revision,"revision",Integer.toString(revision)));
    }

    ObjectNode command(String op) {
        var ids=db.queryForMap("""
            SELECT p.revision,p.version,i.id FROM t_review_period p JOIN t_review_input i
              ON i.month=p.month AND i.revision=p.revision WHERE p.month=? AND i.source_key='adj-shared'
            """,MONTH);
        return json.createObjectNode().put("userId",MEMBER).put("requestId","adj-"+ids.get("revision"))
            .put("indicator","SUPPORT").put("operation",op).put("description","本月复核")
            .put("revision",ids.get("revision").toString()).put("periodVersion",ids.get("version").toString())
            .put("version","0").put("inputId",ids.get("id").toString());
    }

    JsonNode send(ObjectNode command,int expected) throws Exception {
        var connection=org.springframework.jdbc.datasource.DataSourceUtils.getConnection(db.getDataSource());
        var point=connection.setSavepoint();
        var response=mvc.perform(post(BASE+"/changes").contentType("application/json").content(command.toString()))
            .andExpect(status().is(expected)).andReturn().getResponse();
        if (expected!=200) connection.rollback(point);
        connection.releaseSavepoint(point);
        org.springframework.jdbc.datasource.DataSourceUtils.releaseConnection(connection,db.getDataSource());
        return json.readTree(response.getContentAsByteArray()).path("data");
    }
}

@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
class ReviewAdjustmentChangeContractTest extends AdjustmentPublicationFixture {
    @Test void changedDescriptionLeavesTheFilterButReceiptIdentifiesTheSameTask() throws Exception {
        var first=send(command("SET").put("fixedDeduction",1).put("description","pending-review"),200);
        String target="?userId="+MEMBER+"&indicator=SUPPORT&revision=";
        String query="&q=pending-review&pageNum=1&pageSize=10";
        var before=read(BASE+target+first.required("revision").asText()+query);
        assertThat(before.at("/page/total").asInt()).isOne();
        var original=before.at("/page/items/0");
        assertThat(original.path("sourceKey").asText()).isEqualTo("adj-shared");
        assertThat(original.path("effectiveDeduction").decimalValue()).isEqualByComparingTo("1");

        var next=send(command("SET").put("fixedDeduction",0).put("description","已核实免扣"),200);
        String revision=next.required("revision").asText();
        var filtered=read(BASE+target+revision+query);
        assertThat(filtered.at("/page/total").asInt(-1)).isZero();
        assertThat(filtered.at("/page/pageNum").asInt()).isOne();
        assertThat(filtered.path("emptyReason").asText()).isEqualTo("NO_MATCH");
        var detail=read(BASE+"/detail"+target+revision+"&changeId="+next.required("changeId").asText());
        for (var field:new String[]{"userId","indicator","sourceType","sourceKey"})
            assertThat(detail.required(field)).as(field).isEqualTo(original.required(field));
        assertThat(detail.path("inputId")).isEqualTo(next.at("/locator/inputId")).isNotEqualTo(original.path("inputId"));
        assertThat(detail.path("changeId")).isEqualTo(next.path("changeId"));
        assertThat(detail.path("description").asText()).isEqualTo("已核实免扣");
        assertThat(detail.path("effectiveDeduction").isNumber()).isTrue();
        assertThat(detail.path("effectiveDeduction").decimalValue()).isZero();
        assertThat(detail.at("/beforeValue/score").decimalValue()).isEqualByComparingTo("49");
        assertThat(detail.at("/afterValue/score").decimalValue()).isEqualByComparingTo("55");
        assertThat(detail.at("/beforeValue/total").decimalValue()).isEqualByComparingTo("99");
        assertThat(detail.at("/afterValue/total").decimalValue()).isEqualByComparingTo("105");
    }

    @Test void sourceSurvivesNewIdsAndRetriesOnlyReturnReferences() throws Exception {
        var set=command("SET").put("fixedDeduction",0);
        var ref=send(set,200);
        assertThat(send(set,200)).isEqualTo(ref);
        assertThat(ref.has("total")).isFalse();
        assertThat(ref.at("/locator/inputId").asText()).isNotEqualTo(set.path("inputId").asText());
        assertThat(ref.at("/locator/sourceKey").asText()).isEqualTo("adj-shared");
        String detail=BASE+"/detail?userId="+MEMBER+"&indicator=SUPPORT&sourceType=SER01&sourceKey=adj-shared&revision=";
        reject(detail+4,409);
        assertThat(read(detail+5).toString()).contains("effectiveDeduction","本月复核");
        assertThat(read("/api/performance/reviews/2025-05/users/"+MEMBER+"/lines/SUPPORT?revision=5").toString())
            .contains("本月复核","fixedDeduction");
        send(set.put("description","不同内容"),409);
        send(command("RESTORE"),200);
        assertThat(read(detail+6).toString()).contains("1.5");
    }

    @Test void rejectForgedFieldsAndAutomaticCrud() throws Exception {
        var set=command("SET").put("fixedDeduction",0);
        send(set.deepCopy().put("description"," "),422);
        send(set.deepCopy().put("actorId","9651002"),422);
        send(set.deepCopy().put("fixedDeduction",2),422);
        send(set.deepCopy().put("fixedDeduction",0.001),422);
        send(set.deepCopy().put("inputId","9999999999998"),404);
        send(command("ADD"),422);
        send(command("REMOVE"),422);
        send(command("RESTORE"),422);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_adjustment_change",Integer.class)).isZero();
    }
}
