package com.prdmanage.module.performance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.module.performance.review.MonthlyReviewService;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties={"prdmanage.review.history-grants=9651001:2025-05:FIXTURE",
    "prdmanage.review.valid-tasks-from=2025-05","prdmanage.review.grants=9651001:CALCULATE"})
abstract class ReviewAdjustmentEventFixture extends ReviewAdjustmentFixture {
    static final LocalDate MONTH=LocalDate.of(2025,5,1);
    static final String OWNER=Long.toString(LEAD.id());
    static final String RD_MEMBER="9651004";
    @Autowired MonthlyReviewService reviews;
    int serial;

    String revision() {
        return db.queryForObject("SELECT revision FROM t_review_period WHERE month=?",String.class,MONTH);
    }

    void refresh() {
        reviews.calculate(ADMIN,MONTH,Map.of("revision",revision(),"requestId","calc-"+(++serial)));
    }

    ObjectNode body(String indicator) {
        return json.createObjectNode().put("requestId","manual-"+(++serial)).put("revision",revision())
            .put("version","0").put("indicator",indicator);
    }

    ObjectNode change(String user,String indicator,String operation) {
        var version=db.queryForObject("SELECT version FROM t_review_period WHERE month=?",String.class,MONTH);
        return body(indicator).put("userId",user).put("operation",operation).put("periodVersion",version)
                .put("description","复核说明");
    }

    ObjectNode item(String kind,int quantity) {
        return json.createObjectNode().put("kind",kind).put("quantity",quantity)
                .put("provider","研发中心").put("evidenceRef","检验单-001");
    }

    ObjectNode group(String indicator,ObjectNode... items) {
        var result=body(indicator).put("auditVersion",2).put("confirmedZero",items.length==0);
        var events=result.putArray("events");
        for (var item:items) events.add(item);
        result.putArray("removalReasons");
        return result;
    }

    JsonNode submit(String user,ObjectNode body,int expected) throws Exception {
        String sheet="/api/performance/reviews/2025-05/users/"+user+"/events";
        return submitBody(user==null?BASE+"/changes":sheet,user!=null,body,expected);
    }

    JsonNode submitBody(String url,boolean group,JsonNode body,int expected) throws Exception {
        var request=post(url);
        var response=mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)))
                .andExpect(status().is(expected)).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray()).path("data");
    }

    String add(String user,String indicator,ObjectNode item,boolean replaceZero) throws Exception {
        var cmd=change(user,indicator,"ADD");
        cmd.set("event",item);
        if (replaceZero) cmd.put("confirmReplaceZero",true);
        var result=submit(null,cmd,200);
        String key=result.path("locator").path("eventKey").asText();
        assertThat(key).isNotBlank();
        return key;
    }

    JsonNode edit(String user,String indicator,String key,ObjectNode item) throws Exception {
        var cmd=change(user,indicator,"EDIT").put("eventKey",key);
        cmd.set("event",item);
        return submit(null,cmd,200);
    }

    JsonNode remove(String user,String indicator,String key) throws Exception {
        return submit(null,change(user,indicator,"REMOVE").put("eventKey",key).put("description","复核撤销"),200);
    }
}

@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
class ReviewAdjustmentEventContractTest extends ReviewAdjustmentEventFixture {
    @ParameterizedTest @ValueSource(strings={"ADMIN","SUPPORT_LEAD","RD_LEAD"})
    void sameAuthorityOnBothEndpointsIncludingZeroTransitions(String writer) throws Exception {
        String target=writer.equals("ADMIN")?OWNER:MEMBER;
        if (writer.equals("RD_LEAD")) {
            target=RD_MEMBER;
            db.update("UPDATE t_review_assignment SET role_id=-104 WHERE user_id=?",LEAD.id());
            db.update("UPDATE t_user SET department_id=(SELECT id FROM t_department WHERE dept_no='adj-parent') WHERE id=?",target);
        }
        db.update("UPDATE t_user SET department_id=9651010 WHERE id=9651003");
        refresh();
        boolean admin="ADMIN".equals(writer);
        if (!admin) authenticate(LEAD);
        var first=group("STANDARD");
        var receipt=submit(target,first,200);
        assertThat(receipt.has("pendingCount")).isEqualTo(admin);
        if (admin) assertThat(receipt.path("pendingCount").asInt()).isPositive();
        assertThat(submit(target,first,200)).isEqualTo(receipt);
        if (!admin) {
            db.update("UPDATE t_role_data_scope SET scope_code='ALL' WHERE role_id=9651012");
            var full=group("TRAINING");
            var original=submit(target,full,200);
            assertThat(original.path("pendingCount").asInt()).isPositive();
            for (String module:new String[]{"PERFORMANCE","PERFORMANCE_ADJUSTMENT"}) {
                db.update("UPDATE t_role_data_scope SET scope_code='DEPT_ONLY' WHERE role_id=9651012 AND module_code=?",module);
                var replay=submit(target,full,200);
                assertThat(replay.has("pendingCount")).isFalse();
                assertThat(replay.path("revision").asText()).isEqualTo(revision()).isEqualTo(original.path("revision").asText());
                db.update("UPDATE t_role_data_scope SET scope_code='ALL' WHERE role_id=9651012");
            }
        }
        var key=add(target,"STANDARD",item("VIOLATION",1),true);
        var edited=edit(target,"STANDARD",key,item("VIOLATION",2));
        assertThat(edited.path("locator").path("eventKey").asText()).isEqualTo(key);
        var deleted=remove(target,"STANDARD",key);
        assertThat(deleted.path("locator").path("deleted").asBoolean()).isTrue();
        var detail=read(BASE+"/detail?userId="+target+"&indicator=STANDARD&revision="+revision()
                +"&changeId="+deleted.path("changeId").asText());
        assertThat(detail.toString()).contains("复核撤销",key);
        assertThat(read(BASE+"?userId="+target+"&indicator=STANDARD&pageNum=2")
                .path("page").path("total").asInt()).isZero();

        submit(target,group("STANDARD"),200);
        var event=item("VIOLATION",1).put("eventKey","case-001").put("description","初审");
        submit(target,group("STANDARD",event).put("confirmReplaceZero",true),200);
        submit(target,group("STANDARD",event.put("quantity",2).put("description","补正")),200);
        var zero=group("STANDARD");
        zero.withArray("removalReasons").addObject().put("eventKey","case-001").put("reason","撤回");
        submit(target,zero,200);
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM t_review_adjustment_change WHERE month=? AND user_id=? AND operation='CLEAR_ZERO'
                """,Integer.class,MONTH,target)).isEqualTo(2);
    }

    @ParameterizedTest @ValueSource(strings={"list","group"})
    void leadersCannotWriteTheirOwnManagementViaEitherEndpoint(String entry) throws Exception {
        refresh();
        authenticate(LEAD);
        if (entry.equals("group")) submit(OWNER,group("MANAGEMENT"),403);
        else submit(null,change(OWNER,"MANAGEMENT","ADD").set("event",item("VIOLATION",1)),403);
    }

    @ParameterizedTest @ValueSource(strings={"PROPOSAL","CUSTOMER","STANDARD","TRAINING","MANAGEMENT"})
    void rejectInvalidKindsCountsAndRecognizedPoints(String key) throws Exception {
        refresh();
        ObjectNode item=switch(key) {
            case "PROPOSAL" -> item("PROPOSAL",1).put("recognizedPoints",5.01);
            case "CUSTOMER" -> item("PRAISE",1).put("recognizedPoints",1.99);
            case "STANDARD" -> item("VIOLATION",1).put("recognizedPoints",0);
            case "TRAINING" -> item("EXTRA",0);
            default -> item("MISSED",2);
        };
        submit(null,change(OWNER,key,"ADD").set("event",item),422);
    }

    @Test void explicitZeroProposalStillOccupiesTheSingleSlot() throws Exception {
        refresh();
        var item=item("PROPOSAL",1).put("recognizedPoints",0);
        add(OWNER,"PROPOSAL",item,false);
        submit(null,change(OWNER,"PROPOSAL","ADD").set("event",item),422);
    }

    @ParameterizedTest @ValueSource(strings={"missing","extra","duplicate","blank","legacy","unknown","mismatch"})
    void removalsMustMatchRealEventKeys(String invalid) throws Exception {
        refresh();
        String key=add(OWNER,"STANDARD",item("VIOLATION",1),false);
        String other=add(OWNER,"TRAINING",item("EXTRA",1),false);
        var group=group("STANDARD");
        var reasons=group.withArray("removalReasons");
        if (!invalid.equals("missing")) reasons.addObject()
                .put("eventKey",invalid.equals("mismatch")?other:key).put("reason",invalid.equals("blank")?" ":"撤回");
        if (invalid.equals("duplicate") || invalid.equals("extra"))
            reasons.addObject().put("eventKey",invalid.equals("extra")?other:key).put("reason","重复");
        if (invalid.equals("legacy")) group.remove("auditVersion");
        if (invalid.equals("unknown")) group.put("auditVersion",3);
        submit(OWNER,group,422);
    }

    @ParameterizedTest @ValueSource(strings={"single","group"})
    void replacingZeroRequiresConfirmation(String entry) throws Exception {
        refresh();
        submit(OWNER,group("TRAINING"),200);
        var item=item("PLANNED",1);
        if (entry.equals("single")) submit(null,change(OWNER,"TRAINING","ADD").set("event",item),422);
        else submit(OWNER,group("TRAINING",item.put("eventKey","case").put("description","已培训")),422);
    }

    @ParameterizedTest @ValueSource(strings={"move","reuse"})
    void eventKeyMayNotBeReassignedOrResurrected(String pattern) throws Exception {
        refresh();
        String key=add(OWNER,"STANDARD",item("VIOLATION",1),false);
        boolean reuse="reuse".equals(pattern);
        if (reuse) remove(OWNER,"STANDARD",key);
        var item=item("VIOLATION",1).put("eventKey",key).put("description","复用");
        submit(OWNER,group(reuse?"STANDARD":"MANAGEMENT",item),422);
    }

    @Test void legacyEditDoesNotAttributeThePreviousExplanationToAnotherActor() throws Exception {
        refresh();
        String key=add(MEMBER,"STANDARD",item("VIOLATION",1),false);
        authenticate(LEAD);
        var legacy=body("STANDARD").put("confirmedZero",false);
        legacy.putArray("events").add(item("VIOLATION",2).put("eventKey",key));
        submit(MEMBER,legacy,200);
        String target="?userId="+MEMBER+"&indicator=STANDARD&revision="+revision();
        JsonNode row=read(BASE+target+"&q=复核说明").at("/page/items/0");
        JsonNode detail=read(BASE+"/detail"+target+"&eventKey="+key);
        for (var item:java.util.List.of(row,detail)) {
            assertThat(item.path("changedByName").asText()).isEqualTo("同名员工");
            assertThat(item.path("description").asText()).isEqualTo("旧版月表未提供说明");
            assertThat(item.path("retainedDescription").asText()).isEqualTo("复核说明");
        }
        assertThat(read(BASE+target+"&q=旧版月表未提供说明").at("/page/total").asInt()).isOne();
        JsonNode history=read(BASE+"/history"+target+"&eventKey="+key);
        assertThat(history.at("/items/0/description").asText()).isEqualTo("旧版月表未提供说明");
        assertThat(history.at("/items/1/description").asText()).isEqualTo("复核说明");
        assertThat(history.at("/items/1/changedByName").asText()).isEqualTo(ADMIN.displayName());
        assertThat(read("/api/performance/reviews/2025-05/users/"+MEMBER+"/lines/STANDARD?revision="+revision())
                .at("/page/items/0/description").asText()).isEqualTo("复核说明");
    }

    @Test void legacyRemovalRejectedWithoutPublishing() throws Exception {
        refresh();
        add(OWNER,"STANDARD",item("VIOLATION",1),false);
        var remove=body("STANDARD").put("confirmedZero",true);
        remove.putArray("events");
        var unchanged=revision();
        submit(OWNER,remove,422);
        assertThat(revision()).isEqualTo(unchanged);
        assertThat(db.queryForObject("SELECT count(*) FROM t_review_adjustment_change WHERE user_id=? AND operation='REMOVE'",
                Integer.class,OWNER)).isZero();
    }

    @Test void legacyEditAndConfirmedRemovalRemainAuditable() throws Exception {
        refresh();
        String key=add(OWNER,"STANDARD",item("VIOLATION",1),false);
        var legacy=body("STANDARD").put("confirmedZero",false);
        legacy.putArray("events").add(item("VIOLATION",2).put("eventKey",key));
        submit(OWNER,legacy,200);
        var confirmed=group("STANDARD");
        confirmed.withArray("removalReasons").addObject().put("eventKey",key).put("reason","重复登记");
        var receipt=submit(OWNER,confirmed,200);
        assertThat(submit(OWNER,confirmed,200)).isEqualTo(receipt);
        var history=db.queryForList("""
                SELECT description FROM t_review_adjustment_change WHERE user_id=? AND event_key=? ORDER BY to_revision
                """,String.class,OWNER,key);
        assertThat(history).containsExactly("复核说明","旧版月表未提供说明","重复登记");
        assertThat(db.queryForObject("""
                SELECT JSON_UNQUOTE(JSON_EXTRACT(before_value,'$.description'))
                FROM t_review_adjustment_change WHERE user_id=? AND event_key=? AND operation='REMOVE'
                """,String.class,OWNER,key)).isEqualTo("复核说明");
    }
}
