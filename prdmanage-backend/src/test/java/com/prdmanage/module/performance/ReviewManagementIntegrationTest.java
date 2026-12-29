package com.prdmanage.module.performance;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
class ReviewManagementIntegrationTest extends ReviewAdjustmentEventFixture {
    private List<String> scores() {
        return db.queryForList("""
            SELECT CONCAT_WS('/',s.user_id,s.total,l.indicator,l.base,l.score) FROM t_review_sheet s
            JOIN t_review_line l ON l.sheet_id=s.id WHERE s.month=? AND s.revision=?
            ORDER BY s.user_id,l.indicator
            """,String.class,MONTH,revision());
    }

    @ParameterizedTest
    @CsvSource({"-102,9007199254741602","-104,9651004"})
    void memberEntriesAreRecordedWithoutAffectingAnyScore(int role,String target) throws Exception {
        db.update("UPDATE t_review_assignment SET role_id=? WHERE user_id=?",role,LEAD.id());
        db.update("DELETE FROM t_role_permission WHERE role_id=9651012 AND module_code='PERFORMANCE_ADJUSTMENT'");
        refresh();
        var baseline=scores();
        assertThat(baseline).isNotEmpty();
        authenticate(LEAD);
        String key=add(target,"MANAGEMENT",item("VIOLATION",1),false);
        assertThat(scores()).isEqualTo(baseline);
        edit(target,"MANAGEMENT",key,item("VIOLATION",2));
        refresh();
        assertThat(scores()).isEqualTo(baseline);
        String params="?indicator=MANAGEMENT&userId="+target;
        var row=read(BASE+params).at("/page/items/0");
        assertThat(row.path("quantity").asInt()).isEqualTo(2);
        assertThat(row.path("scoringMode").asText()).isEqualTo("RECORD_ONLY");
        assertThat(row.hasNonNull("signedPoints")).isFalse();
        var change=remove(target,"MANAGEMENT",key);
        String query=params+"&revision="+revision()+"&changeId="+change.required("changeId").asText();
        assertThat(db.queryForObject("""
            SELECT COUNT(*) FROM t_review_adjustment_change
            WHERE event_key=? AND indicator='MANAGEMENT'
              AND JSON_UNQUOTE(JSON_EXTRACT(before_value,'$.scoringMode'))='RECORD_ONLY'
              AND JSON_UNQUOTE(JSON_EXTRACT(after_value,'$.scoringMode'))='RECORD_ONLY'
            """,Integer.class,key)).isEqualTo(3);
        // Simulate pre-mode audit JSON. Its historical sheet still determines the mode.
        db.update("""
            UPDATE t_review_adjustment_change SET before_value=JSON_REMOVE(before_value,'$.scoringMode'),
                after_value=JSON_REMOVE(after_value,'$.scoringMode') WHERE event_key=? AND indicator='MANAGEMENT'
            """,key);
        var detail=read(BASE+"/detail"+query);
        assertThat(detail.at("/beforeValue/scoringMode").asText()).isEqualTo("RECORD_ONLY");
        assertThat(detail.at("/beforeValue/signedPoints").isNull()).isTrue();
        var history=read(BASE+"/history"+query);
        assertThat(history.path("total").asInt()).isEqualTo(3);
        for (var event:history.path("items")) {
            assertThat(event.at("/beforeValue/scoringMode").asText()).isEqualTo("RECORD_ONLY");
            assertThat(event.at("/afterValue/scoringMode").asText()).isEqualTo("RECORD_ONLY");
            assertThat(event.required("scoreDelta").decimalValue()).isZero();
            assertThat(event.required("totalDelta").decimalValue()).isZero();
        }
        refresh();
        assertThat(scores()).isEqualTo(baseline);
    }

    @Test void recordOnlyIsNotAnOverrideOrSheetField() throws Exception {
        refresh();
        submit(MEMBER,group("MANAGEMENT"),422);
    }

    @ParameterizedTest
    @CsvSource({"VIOLATION,0,valid","MISSED,1,valid","VIOLATION,1,points","VIOLATION,1,mode"})
    void rejectsInvalidRegistrations(String kind,int quantity,String extra) throws Exception {
        refresh();
        var invalid=item(kind,quantity);
        if ("points".equals(extra)) invalid.put("recognizedPoints",0);
        if ("mode".equals(extra)) invalid.put("scoringMode","SCORED");
        submit(null,change(MEMBER,"MANAGEMENT","ADD").set("event",invalid),422);
    }
}
