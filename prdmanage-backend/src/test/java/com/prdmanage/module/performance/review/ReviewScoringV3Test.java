package com.prdmanage.module.performance.review;

import com.prdmanage.module.performance.review.MonthlyReviewScorer.Event;
import com.prdmanage.module.performance.review.ReviewTaskSelection.Task;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static com.prdmanage.module.performance.review.ReviewRuleSet.V3;
import static org.assertj.core.api.Assertions.*;

class ReviewScoringV3Test {
    static final LocalDate END = LocalDate.of(2026,12,29);
    static final BigDecimal BASE = BigDecimal.valueOf(50);

    private Task item(String type, int key, LocalDate plan, LocalDate done) {
        return ReviewTaskSelection.classify(type,"K"+key,null,"1","验收",plan,done,
                done==null?"WORKING":"DONE",Set.of(1L,2L),END,false,false,true);
    }

    @ParameterizedTest(name="{0}")
    @CsvSource({
        "T01,0,0,0,0,0,,50", "T02,1,0,0,0,0,,50", "T03,30,0,0,0,0,,50", "T04,34,0,0,0,0,,50",
        "T05,35,0,0,0,0,,52","T06,40,0,0,0,0,,54","T07,45,0,0,0,0,,56","T08,50,0,0,0,0,,58",
        "T09,55,0,0,0,0,,60","T10,100,0,0,0,0,,60","T11,35,0,1,0,0,,50","T12,40,0,4,0,0,,50",
        "T13,55,0,10,0,0,,50","T14,40,0,4,0,0,0,54","T15,40,0,4,0,0,1,51","T16,35,0,0,20,0,,52",
        "T17,40,10,0,0,0,,52","T18,35,0,0,1,2,,50","T19,55,0,0,0,0,,20","T20,1,0,1,0,0,,19",
        "T32,40,5,0,1,1,,51","T32免扣,40,5,0,1,1,0,53","T33,2,0,1,0,0,,49"
    })
    void thresholds(String test,int n,int missing,int days,int working,int late,BigDecimal fixed,int expected) {
        for (boolean support : List.of(true,false)) {
            String type = support ? "COM04" : "RD_TASK";
            String indicator = support ? "SUPPORT" : "RD";
            var base = test.equals("T19") || test.equals("T20") ? BigDecimal.valueOf(20) : BASE;
            var tasks = new ArrayList<Task>();
            for (int i=0; i<n; i++)
                tasks.add(item(type,i,i>=n-missing?null:END.minusDays(i==0||test.equals("T33")?days:0),END));
            for (int i=0; i<working; i++) tasks.add(item(type,n+i,END.minusDays(late),null));
            var key = new ReviewAdjustmentDecision.Key(1L,indicator,type,late>0?"K"+n:"K0");
            var scoped = ReviewTaskSelection.adjusted(tasks,Set.of(1L),1L,
                    fixed==null?Map.of():Map.of(key,new ReviewAdjustmentDecision(1L,fixed)),true);
            var totals = MonthlyReviewScorer.totals(support,scoped);
            assertThat(totals.completed()).isEqualTo(n);
            assertThat(totals.planned()).isEqualTo(n-missing);
            if (missing>0) assertThat(tasks.get(n-1).reason()).contains("缺计划日");
            var result=V3.tasks(support,base,scoped,true);
            assertThat(result.score()).isEqualByComparingTo(Integer.toString(expected));
            if (test.equals("T11")) assertThat(base.add(result.bonus()).subtract(result.deduction())).isEqualByComparingTo("50.5");
            if (test.equals("T14")) {
                var restored=ReviewTaskSelection.adjusted(tasks,Set.of(1L),1L,
                        Map.of(key,new ReviewAdjustmentDecision(2L,null)),true);
                assertThat(V3.tasks(support,base,restored,true).score()).isEqualByComparingTo("50");
            }
        }
    }

    @Test void T25CrossMonthAndT26SharedOwners() {
        var day=END.withDayOfMonth(1);
        var prior=item("RD_TASK",0,day.minusDays(3),day);
        assertThat(prior.overdueDays()).isOne();
        var shared=item("RD_TASK",1,END.minusDays(4),END);
        var waiver=new ReviewAdjustmentDecision.Key(1L,"RD","RD_TASK","K1");
        for (long id : List.of(1L,2L)) {
            var one=ReviewTaskSelection.adjusted(List.of(shared,shared),Set.of(id),id,Map.of());
            assertThat(MonthlyReviewScorer.totals(false,one).completed()).isOne();
            assertThat(V3.tasks(false,BASE,one,true).deduction()).isEqualByComparingTo("2");
            var revised=ReviewTaskSelection.adjusted(List.of(prior,shared,shared),Set.of(id),id,
                    Map.of(waiver,new ReviewAdjustmentDecision(7L,BigDecimal.ZERO)));
            assertThat(MonthlyReviewScorer.totals(false,revised).completed()).isEqualTo(2);
            assertThat(V3.tasks(false,BASE,revised,true).deduction()).isEqualByComparingTo(id==1?"0.5":"2.5");
        }
    }

    @Test void T22ToT24AndT29ToT31() {
        var two=new Event("PROPOSAL",1,BigDecimal.valueOf(2));
        var proposals=List.of(two,two,new Event("PROPOSAL",1,BigDecimal.valueOf(3)));
        var score=V3.manual("PROPOSAL",BigDecimal.ZERO,proposals,false);
        assertThat(score.bonus()).isEqualByComparingTo("7");
        assertThat(score.score()).isEqualByComparingTo("5");
        assertThat(V3.manual("PROPOSAL",BigDecimal.ZERO,proposals.subList(0,2),false).score()).isEqualByComparingTo("4");
        assertThatThrownBy(()->ReviewRuleSet.V2E.manual("PROPOSAL",BigDecimal.ZERO,proposals,false))
                .hasMessageContaining("一次");
        for (int count:new int[]{1,5,6}) assertThat(V3.manual("STANDARD",BigDecimal.valueOf(15),
                List.of(new Event("VIOLATION",count,null)),false).score()).isEqualByComparingTo(count==1?"12":"0");
        check("TRAINING",5,"EXTRA",4,"10");
        check("TRAINING",5,"MISSED",1,"0");
        check("TRAINING",5,"PLANNED",1,"5");
        check("MANAGEMENT",5,"VIOLATION",1,"3");
        check("CUSTOMER",10,"GENERAL",1,"9");
        check("CUSTOMER",10,"SERIOUS",1,"8");
        check("CUSTOMER",10,"MAJOR",1,"5");
        assertThat(V3.manual("CUSTOMER",BigDecimal.TEN,List.of(new Event("PRAISE",1,new BigDecimal("2.5"))),
                false).score()).isEqualByComparingTo("12.5");
        assertThat(V3.manual("CUSTOMER",BigDecimal.TEN,List.of(),false).score()).isEqualByComparingTo("10");
        assertThat(V3.manual("PROPOSAL",BigDecimal.ZERO,List.of(),false).score()).isZero();
    }

    private void check(String key,int base,String event,int count,String expected) {
        assertThat(V3.manual(key,BigDecimal.valueOf(base),List.of(new Event(event,count,null)),false)
                .score()).isEqualByComparingTo(expected);
    }

    @Test void missingPlanDoesNotOverrideConflictsOrUnverifiedOwners() {
        for (String type:List.of("COM04","BSAL05","BSCM04","SER01","SER02","RD_TASK")) {
            var missing=item(type,1,null,END);
            assertThat(missing.state()).isEqualTo("INCLUDED");
            assertThat(missing.overdueDays()).isZero();
            for (String q:List.of("CONFLICT","MISSING_NODE","DONE")) {
                var unknown=ReviewTaskSelection.classify(type,"2",null,"1","未知",null,END,q,Set.of(),END,
                        false,false,true);
                assertThat(unknown.state()).isEqualTo("PENDING");
            }
        }
    }
}
