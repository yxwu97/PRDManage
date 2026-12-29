package com.prdmanage.module.performance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
class ReviewAdjustmentEventIntegrationTest extends ReviewAdjustmentEventFixture {
    @org.springframework.beans.factory.annotation.Autowired
    com.prdmanage.module.performance.review.ReviewRefreshMapper pending;

    private void reassign(Integer role) {
        db.update("UPDATE t_review_assignment SET role_id=?,version=version+1 WHERE user_id=?",role,LEAD.id());
        pending.markRoleChange(MONTH);
        refresh();
        assertThat(pending.rolePending(MONTH)).isFalse();
    }

    private List<String> eventSnapshot() {
        return db.queryForList("""
            SELECT CONCAT_WS('/',e.event_key,e.status,e.version,e.adjustment_change_id)
            FROM t_review_sheet s JOIN t_review_event e ON e.sheet_id=s.id
            WHERE s.user_id=? AND s.month=? AND s.revision=? ORDER BY e.event_key
            """,String.class,LEAD.id(),MONTH,revision());
    }

    @Test void reentryRestoresTheLastCompleteEventSetIncludingZeroAndAdjustmentLinks() throws Exception {
        refresh();
        submit(OWNER,group("TRAINING"),200);
        add(OWNER,"MANAGEMENT",item("VIOLATION",1),false);
        var before=eventSnapshot();
        assertThat(before).hasSize(2).anyMatch(v->v.contains("/ZERO/"));
        reassign(null);
        assertThat(eventSnapshot()).isEmpty();
        reassign(-101);
        assertThat(eventSnapshot()).isEqualTo(before);
        assertThat(db.queryForObject("""
            SELECT COUNT(*) FROM t_review_line l JOIN t_review_sheet s ON s.id=l.sheet_id
            WHERE s.month=? AND s.revision=? AND s.user_id=? AND l.indicator='MANAGEMENT'
            """,Integer.class,MONTH,revision(),LEAD.id())).isZero();
        reassign(-104);
        verify("MANAGEMENT","3");
        assertThat(eventSnapshot()).isEqualTo(before);
    }

    @Test void reentryDoesNotResurrectRemovedEventsFromOlderRevisions() throws Exception {
        refresh();
        var key=add(OWNER,"STANDARD",item("VIOLATION",1),false);
        remove(OWNER,"STANDARD",key);
        assertThat(eventSnapshot()).isEmpty();
        reassign(null);
        reassign(-102);
        assertThat(eventSnapshot()).isEmpty();
        verify("STANDARD","10");
    }

    private BigDecimal score(LocalDate month,String key) {
        return db.queryForObject("""
                SELECT l.score FROM t_review_line l JOIN t_review_sheet s ON s.id=l.sheet_id
                JOIN t_review_period p ON p.month=s.month AND p.revision=s.revision
                WHERE s.user_id=? AND s.month=? AND l.indicator=?
                """,BigDecimal.class,OWNER,month,key);
    }

    private void verify(String indicator,String expected) {
        assertThat(score(MONTH,indicator)).as(indicator+" / revision "+revision()).isEqualByComparingTo(expected);
    }

    private JsonNode evidence(String indicator) throws Exception {
        return read("/api/performance/reviews/2025-05/users/"+OWNER+"/lines/"+indicator+"?revision="+revision());
    }

    private record Step(String kind,int quantity,int signed,int score,int total) {}

    // Independent support-lead examples, with no OA or RD tasks. Each deletion restores 100.
    private static Stream<Arguments> manualChanges() {
        return Stream.of(
            Arguments.of("STANDARD",10,List.of(new Step("VIOLATION",1,-3,7,97),new Step("VIOLATION",2,-6,4,94))),
            Arguments.of("TRAINING",5,List.of(new Step("PLANNED",1,0,5,100),new Step("EXTRA",1,2,7,102),
                new Step("MISSED",1,-5,0,95))),
            Arguments.of("CUSTOMER",10,List.of(new Step("SERIOUS",1,-2,8,98),new Step("PRAISE",1,3,13,103))),
            Arguments.of("MANAGEMENT",5,List.of(new Step("VIOLATION",1,-2,3,98),new Step("VIOLATION",2,-4,1,96))),
            Arguments.of("PROPOSAL",0,List.of(new Step("PROPOSAL",1,3,3,103),new Step("PROPOSAL",1,5,5,105)))
        );
    }

    private ObjectNode content(Step step) {
        var event=item(step.kind(),step.quantity());
        if (step.kind().equals("PRAISE") || step.kind().equals("PROPOSAL")) event.put("recognizedPoints",step.signed());
        return event;
    }

    private static void points(JsonNode value,int expected) {
        assertThat(value.isNumber()).as("expected %s points, received %s",expected,value).isTrue();
        assertThat(value.decimalValue()).isEqualByComparingTo(BigDecimal.valueOf(expected));
    }

    private void checkManual(String indicator,String key,Step expected,String removedChange) throws Exception {
        boolean removed=removedChange!=null;
        String target="?revision="+revision()+"&userId="+OWNER+"&indicator="+indicator;
        var list=read(BASE+target);
        var sheet=read("/api/performance/reviews/2025-05/users/"+OWNER+"?revision="+revision());
        var line=evidence(indicator);
        var detail=read(BASE+"/detail"+target+(removed?"&changeId="+removedChange:"&eventKey="+key));
        assertThat(list.path("revision")).isEqualTo(sheet.path("revision"));
        assertThat(list.at("/page/total").asInt(-1)).isEqualTo(removed?0:1);
        assertThat(line.at("/page/total")).isEqualTo(list.at("/page/total"));
        assertThat(line.path("confirmedZero").asBoolean(true)).isFalse();
        points(sheet.path("scores").path(indicator),expected.score());
        points(line.path("score"),expected.score());
        points(sheet.path("total"),expected.total());
        points(detail.at("/afterValue/score"),expected.score());
        points(detail.at("/afterValue/total"),expected.total());
        assertThat(detail.path("eventKey").asText()).isEqualTo(key);
        assertThat(detail.path("deleted").asBoolean()).isEqualTo(removed);
        if (removed) {
            assertThat(detail.path("description").asText()).isEqualTo("复核撤销");
            assertThat(detail.at("/beforeValue/evidenceRef").asText()).isEqualTo("检验单-001");
            return;
        }
        points(detail.path("score"),expected.score());
        points(detail.path("total"),expected.total());
        points(detail.path("signedPoints"),expected.signed());
        points(list.at("/page/items/0/signedPoints"),expected.signed());
        for (var row:List.of(list.at("/page/items/0"),line.at("/page/items/0"),detail)) {
            assertThat(row.path("eventKey").asText()).isEqualTo(key);
            assertThat(row.path("changeId")).isEqualTo(detail.path("changeId"));
            for (var field:content(expected).properties()) {
                var value=row.path(field.getKey());
                if (field.getValue().isNumber()) points(value,field.getValue().asInt());
                else assertThat(value).as(field.getKey()).isEqualTo(field.getValue());
            }
        }
    }

    private void checkUnchangedMember(String control) throws Exception {
        var other=read(BASE+"/detail?revision="+revision()+"&userId="+MEMBER+"&indicator=STANDARD&eventKey="+control);
        points(other.path("score"),12);
        points(other.path("total"),97);
    }

    @ParameterizedTest @MethodSource("manualChanges")
    void listAndMonthlyEvidenceAgreeAfterEachChange(String indicator,int base,List<Step> steps) throws Exception {
        refresh();
        var control=add(MEMBER,"STANDARD",item("VIOLATION",1),false);
        var key=add(OWNER,indicator,content(steps.getFirst()),false);
        for (int i=0;i<steps.size();i++) {
            var step=steps.get(i);
            if (i==1) edit(OWNER,indicator,key,content(step));
            if (i==2) submit(OWNER,group(indicator,content(step).put("eventKey",key).put("description","月表补正")),200);
            checkManual(indicator,key,step,null);
            checkUnchangedMember(control);
        }
        var deleted=remove(OWNER,indicator,key);
        checkManual(indicator,key,new Step(null,0,0,base,100),deleted.path("changeId").asText());
        checkUnchangedMember(control);
    }

    private void verifyBatchImpact(String revision) throws Exception {
        var history=read(BASE+"/history?revision="+revision+"&userId="+OWNER+"&indicator=TRAINING").path("items");
        assertThat(history.get(0).path("toRevision").asText()).isEqualTo(revision);
        assertThat(history.get(1).path("toRevision").asText()).isEqualTo(revision);
        assertThat(history.at("/0/afterValue/baselineScore").decimalValue()).isEqualByComparingTo("7");
        assertThat(history.at("/0/afterValue/score").decimalValue()).isEqualByComparingTo("4");
        assertThat(history.at("/0/afterValue/total").decimalValue()).isEqualByComparingTo("99");
        for (var field:new String[]{"score","total","baselineScore","baselineTotal"})
            assertThat(history.at("/1/afterValue/"+field).isNull()).as(field).isTrue();
    }

    @Test void fiveManualIndicatorsScoreIndependentlyAndRemovalRevertsToDefault() throws Exception {
        refresh();
        String key=add(OWNER,"STANDARD",item("VIOLATION",1),false);
        verify("STANDARD","7");
        edit(OWNER,"STANDARD",key,item("VIOLATION",2));
        verify("STANDARD","4");
        remove(OWNER,"STANDARD",key);
        verify("STANDARD","10");
        assertThat(evidence("STANDARD").path("confirmedZero").asBoolean()).isFalse();

        String extra=add(OWNER,"TRAINING",item("EXTRA",3),false);
        verify("TRAINING","10");
        add(OWNER,"TRAINING",item("MISSED",1),false);
        verify("TRAINING","6");
        remove(OWNER,"TRAINING",extra);
        verify("TRAINING","0");

        String complaint=add(OWNER,"CUSTOMER",item("SERIOUS",1),false);
        String praise=add(OWNER,"CUSTOMER",item("PRAISE",1).put("recognizedPoints",3),false);
        verify("CUSTOMER","11");
        remove(OWNER,"CUSTOMER",complaint);
        verify("CUSTOMER","13");

        String management=add(OWNER,"MANAGEMENT",item("VIOLATION",1),false);
        verify("MANAGEMENT","3");
        edit(OWNER,"MANAGEMENT",management,item("VIOLATION",4));
        verify("MANAGEMENT","0");
        String proposal=add(OWNER,"PROPOSAL",item("PROPOSAL",1).put("recognizedPoints",0),false);
        verify("PROPOSAL","0");
        assertThat(evidence("PROPOSAL").path("page").path("total").asInt()).isOne();
        edit(OWNER,"PROPOSAL",proposal,item("PROPOSAL",1).put("recognizedPoints",4.25));
        verify("PROPOSAL","4.25");
        for (int run=0; run<3; run++) refresh();
        verify("CUSTOMER","13");
        verify("TRAINING","0");
        assertThat(evidence("CUSTOMER").path("page").path("items").get(0).path("eventKey").asText()).isEqualTo(praise);
        assertThat(db.queryForObject("""
                SELECT total FROM t_review_sheet WHERE month=? AND user_id=? AND revision=?
                """,BigDecimal.class,MONTH,OWNER,revision())).isEqualByComparingTo("97.25");
    }

    @Test void aGroupChangeOnlyTouchesChangedEventsAndPreservesOldLongEvidence() throws Exception {
        refresh();
        String provider="部".repeat(200);
        String reference="证".repeat(512);
        var legacy=body("TRAINING").put("confirmedZero",false);
        var old=item("PLANNED",1).put("eventKey","old").put("provider",provider).put("evidenceRef",reference);
        legacy.putArray("events").add(old);
        submit(OWNER,legacy,200);
        var first=evidence("TRAINING").path("page").path("items").get(0);
        var other=add(OWNER,"TRAINING",item("EXTRA",1),false);
        verify("TRAINING","7");
        var edited=item("EXTRA",2).put("eventKey",other).put("description","更正培训次数");
        var added=item("MISSED",1).put("eventKey","missed").put("description","缺席");
        submit(OWNER,group("TRAINING",old,edited,added),200);
        String batch=revision();
        verify("TRAINING","4");
        verifyBatchImpact(batch);
        assertThat(db.queryForList("""
                SELECT operation FROM t_review_adjustment_change WHERE month=? AND user_id=? AND to_revision=?
                """,String.class,MONTH,OWNER,batch)).containsExactlyInAnyOrder("ADD","EDIT");
        remove(OWNER,"TRAINING",other);
        verify("TRAINING","0");
        for (int i=0;i<3;i++) refresh();

        var result=evidence("TRAINING").path("page");
        assertThat(result.path("total").asInt()).isEqualTo(2);
        assertThat(result.path("items").get(1)).isEqualTo(first);
        var versions=db.queryForList("""
                SELECT e.version FROM t_review_event e JOIN t_review_sheet s ON s.id=e.sheet_id
                WHERE s.month=? AND s.user_id=? AND e.event_key='old' ORDER BY s.revision
                """,Long.class,MONTH,OWNER);
        assertThat(versions).hasSize(7).containsOnly(0L);
        var change=edit(OWNER,"TRAINING","old",item("PLANNED",2).put("provider",provider).put("evidenceRef",reference));
        var row=evidence("TRAINING").path("page").path("items").get(1);
        assertThat(row.path("changeId").asText()).isEqualTo(change.path("changeId").asText());
        assertThat(row.path("provider").asText()).isEqualTo(provider);
        assertThat(row.path("evidenceRef").asText()).isEqualTo(reference);
        verify("TRAINING","0");
    }

    @Test void oldGroupRequestRequiresExplicitUpgradeToRuleTwo() throws Exception {
        var old=body("MANAGEMENT").put("confirmedZero",false);
        old.putArray("events").add(item("VIOLATION",1).put("eventKey","before-rollout"));
        submit(OWNER,old,409);
        assertThat(revision()).isEqualTo("3");
        refresh();
        submit(OWNER,old.put("revision",revision()).put("requestId","after-upgrade"),200);
        verify("MANAGEMENT","3");
        assertThat(db.queryForList("""
                SELECT rule_version FROM t_review_sheet WHERE month=? AND user_id=? ORDER BY revision
                """,String.class,MONTH,OWNER)).containsExactly("1","2","2");
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM t_review_adjustment_change WHERE month=? AND user_id=? AND rule_version='2'
                    AND event_key='before-rollout' AND origin='SHEET' AND from_revision=4 AND to_revision=5
                """,Integer.class,MONTH,OWNER)).isOne();
    }

    @Test void deletingFinalEventBeforeActivationOfRuleTwoRemainsPending() throws Exception {
        var april=MONTH.minusMonths(1);
        db.update("""
                INSERT INTO t_review_member(month,user_id,role_id,department_id,display_name,scope_kind)
                VALUES(?,?,-102,1,'组长','TEAM')
                """,april,OWNER);
        reviews.calculate(ADMIN,april,Map.of("requestId","april"));
        var add=change(OWNER,"STANDARD","ADD").put("revision","1").put("periodVersion","1");
        add.set("event",item("VIOLATION",1));
        var response=postApril(add);
        assertThat(score(april,"STANDARD")).isEqualByComparingTo("7");
        var del=change(OWNER,"STANDARD","REMOVE").put("eventKey",response.path("locator").path("eventKey").asText())
            .put("revision","2").put("periodVersion","2");
        postApril(del);
        assertThat(score(april,"STANDARD")).isNull();
    }

    private JsonNode postApril(JsonNode body) throws Exception {
        return submitBody(BASE.replace("2025-05","2025-04")+"/changes",false,body,200);
    }
}
