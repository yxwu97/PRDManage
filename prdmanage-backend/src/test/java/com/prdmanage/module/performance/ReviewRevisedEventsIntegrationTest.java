package com.prdmanage.module.performance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.assertThat;

/** V3 checks through both write endpoints, with previous versions retained by the publication transaction. */
@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
class ReviewRevisedEventsIntegrationTest extends ReviewAdjustmentEventFixture {
    private static final String USERS="/api/performance/reviews/2025-05/users/";

    private void revised() {
        db.update("UPDATE t_review_cutover SET scoring_from_month=? WHERE id=1",MONTH);
        refresh();
        assertThat(db.queryForObject("SELECT rule_version FROM t_review_period WHERE month=?",String.class,MONTH))
                .isEqualTo("3");
    }

    private JsonNode sheet(String user) throws Exception {
        return read(USERS+user+"?revision="+revision());
    }

    private JsonNode line(String user,String key) throws Exception {
        return read(USERS+user+"/lines/"+key+"?revision="+revision());
    }

    private static void points(JsonNode value,String expected) {
        assertThat(value.isNumber()).as("Expected %s, received %s",expected,value).isTrue();
        assertThat(value.decimalValue()).isEqualByComparingTo(expected);
    }

    private ObjectNode recognized(String kind,String value) {
        return item(kind,1).put("recognizedPoints",new BigDecimal(value));
    }

    @Test void t22MultipleProposalsRetainTheirKeysAndRawPointsThroughBothForms() throws Exception {
        revised();
        String key="PROPOSAL";
        var first=recognized(key,"2").put("eventKey","proposal-A").put("description","提案甲");
        var second=recognized(key,"2").put("eventKey","proposal-B").put("description","提案乙");
        var request=group(key,first,second);
        var receipt=submit(MEMBER,request,200);
        assertThat(submit(MEMBER,request,200)).isEqualTo(receipt);
        points(sheet(MEMBER).at("/scores/PROPOSAL"),"4");
        String third=add(MEMBER,key,recognized(key,"3"),false);
        var evidence=line(MEMBER,key);
        points(evidence.path("bonus"),"7");
        points(evidence.path("score"),"5");
        assertThat(evidence.at("/page/total").asInt()).isEqualTo(3);
        var list=read(BASE+"?userId="+MEMBER+"&indicator=PROPOSAL&revision="+revision());
        assertThat(list.at("/page/total").asInt()).isEqualTo(3);
        BigDecimal raw=BigDecimal.ZERO;
        for (var entry:list.at("/page/items")) {
            points(entry.path("recognizedPoints"),third.equals(entry.path("eventKey").asText())?"3":"2");
            assertThat(entry.path("changeId").asText()).isNotBlank();
            raw=raw.add(entry.path("signedPoints").decimalValue());
        }
        assertThat(raw).isEqualByComparingTo("7");
        remove(MEMBER,key,third);
        points(sheet(MEMBER).at("/scores/PROPOSAL"),"4");
        assertThat(line(MEMBER,key).at("/page/total").asInt()).isEqualTo(2);
        edit(MEMBER,key,"proposal-B",recognized(key,"4.50"));
        points(line(MEMBER,key).path("score"),"5");
        points(line(MEMBER,key).path("bonus"),"6.50");
        var changed=group(key,first);
        changed.withArray("removalReasons").addObject().put("eventKey","proposal-B").put("reason","复核撤销");
        submit(MEMBER,changed,200);
        points(line(MEMBER,key).path("score"),"2");
        assertThat(read(BASE+"/history?userId="+MEMBER+"&indicator=PROPOSAL&eventKey=proposal-B&revision="+revision())
                .path("total").asInt()).isEqualTo(3);
    }

    @Test void t23And24ApplyEveryViolationAndCapTrainingWithoutTransferringDeductions() throws Exception {
        revised();
        var key=add(MEMBER,"STANDARD",item("VIOLATION",1),false);
        points(sheet(MEMBER).at("/scores/STANDARD"),"12");
        for (int n : List.of(5,6)) {
            edit(MEMBER,"STANDARD",key,item("VIOLATION",n));
            points(line(MEMBER,"STANDARD").path("score"),"0");
        }
        add(MEMBER,"TRAINING",item("EXTRA",4),false);
        points(sheet(MEMBER).at("/scores/TRAINING"),"10");
    }

    @Test void t30PreserveLegacyRegistrationButHideItAndBlockNewEntriesForBothMemberRoles() throws Exception {
        refresh();
        var old=add(MEMBER,"MANAGEMENT",item("VIOLATION",1),false);
        var oldRevision=revision();
        assertThat(read(BASE+"?indicator=MANAGEMENT&userId="+MEMBER).at("/page/total").asInt()).isEqualTo(1);
        revised();
        String current=revision();
        for (String member:List.of(MEMBER,RD_MEMBER)) {
            var user=sheet(member);
            assertThat(user.path("scores").has("MANAGEMENT")).isFalse();
            assertThat(user.path("adjustmentActions").has("MANAGEMENT")).isFalse();
            assertThat(read(BASE+"/people?userId="+member).at("/items/0/actions").has("MANAGEMENT")).isFalse();
            String query="?indicator=MANAGEMENT&userId="+member+"&revision="+current;
            var page=read(BASE+query);
            assertThat(page.path("allowedCreates").isEmpty()).isTrue();
            assertThat(page.at("/page/total").asInt()).isZero();
            assertThat(read(BASE+"/editor-context"+query).path("actions").isEmpty()).isTrue();
            submit(null,change(member,"MANAGEMENT","ADD").set("event",item("VIOLATION",1)),422);
            submit(member,group("MANAGEMENT",item("VIOLATION",1).put("eventKey","blocked")
                    .put("description","越界登记")),422);
        }
        assertThat(revision()).isEqualTo(current);
        assertThat(db.queryForObject("""
            SELECT COUNT(*) FROM t_review_event e JOIN t_review_sheet s ON s.id=e.sheet_id
            WHERE s.month=? AND s.user_id=? AND s.revision IN (?,?) AND e.event_key=? AND e.quantity=1
            """,Integer.class,MONTH,MEMBER,oldRevision,current,old)).isEqualTo(2);
        add(OWNER,"MANAGEMENT",item("VIOLATION",1),false);
        points(sheet(OWNER).at("/scores/MANAGEMENT"),"3");
        assertThat(read(BASE+"?indicator=MANAGEMENT").at("/page/total").asInt()).isEqualTo(1);
    }

    @Test void t31PraiseKeepsHalfPointsWithoutAnAttachment() throws Exception {
        revised();
        var event=recognized("PRAISE","2.5").put("eventKey","praise").put("description","终端客户书面表扬");
        submit(MEMBER,group("CUSTOMER",event),200);
        points(line(MEMBER,"CUSTOMER").path("score"),"12.5");
        points(sheet(MEMBER).at("/scores/CUSTOMER"),"12.5");
        points(sheet(MEMBER).path("total"),"102.5");
    }

    @ParameterizedTest @ValueSource(strings={"legacy","blank","noReason","1.99","5.01","2.555"})
    void t31RejectUnexplainedOrOutOfRangePraise(String variant) throws Exception {
        revised();
        String version=revision();
        var event=recognized("PRAISE","2.5");
        switch (variant) {
            case "legacy" -> {
                var old=body("CUSTOMER").put("confirmedZero",false);
                old.putArray("events").add(event.put("eventKey","old-praise"));
                submit(MEMBER,old,422);
            }
            case "blank" -> submit(MEMBER,group("CUSTOMER",event.put("eventKey","blank").put("description"," ")),422);
            case "noReason" -> submit(null,change(MEMBER,"CUSTOMER","ADD").put("description"," ").set("event",event),422);
            default -> submit(null,change(MEMBER,"CUSTOMER","ADD").set("event",recognized("PRAISE",variant)),422);
        }
        assertThat(revision()).isEqualTo(version);
    }
}
