package com.prdmanage.module.performance;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.common.ApiException;
import com.prdmanage.module.performance.review.*;
import com.prdmanage.module.performance.review.ReviewAdjustmentDecision.Key;
import com.prdmanage.module.performance.review.ReviewTaskSelection.Task;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.*;

class ReviewAdjustmentScoringTest {
    private static final LocalDate END = LocalDate.of(2026,12,31);
    private static final Map<Long,String> ROLES = Map.of(1L,"SUPPORT_MEMBER",2L,"SUPPORT_MEMBER",3L,"SUPPORT_LEAD",
            4L,"RD_MEMBER",5L,"RD_LEAD");
    private final Map<Key,ReviewAdjustmentDecision> decisions = new HashMap<>();

    @ParameterizedTest
    @CsvSource({
        "COM04,02任务确认与处理,03检查确认,JIHUAWCRQ,TJRQ02",
        "BSAL05,06软件处理,07软件归档,JIHRJDZRQ,TIJSJ",
        "BSAL05,06软件处理,08到货验收,JIHRJDZRQ,TIJSJ",
        "SER01,05D工程师处理,06任务关闭,SHENQRQ,TJRQ05D",
        "SER01,05D工程师处理（图书）,00结束,SHENQRQ,TJRQ05D",
        "BSCM04,04问题处理,05归档确认,YUJWCRQ,SHIJWCRQ",
        "SER02,05工程师现场处理,08任务关闭审批,SHENQRQ,TJRQ05"
    })
    void oaSelectionIsUnchanged(String type,String working,String done,String planField,String completionField) {
        var row=JsonNodeFactory.instance.objectNode().put("NODENAME",working)
            .put(planField,planField.equals("SHENQRQ")?"2026-12-03":"2026-12-10")
            .put(completionField,"2026-12-12");
        var rows=JsonNodeFactory.instance.arrayNode().add(row);
        assertThat(ReviewOaEvidence.parse(type,rows).quality()).isEqualTo("WORKING");
        assertThat(ReviewOaEvidence.parse(type,rows).completedAt()).isNull();
        row.put("NODENAME",working+"其他");
        assertThat(ReviewOaEvidence.parse(type,rows).quality()).isEqualTo("UNASSIGNED");
        row.put("NODENAME",done);
        var fact=ReviewOaEvidence.parse(type,rows);
        assertThat(fact.quality()).isEqualTo("DONE");
        assertThat(fact.planOn()).isEqualTo("2026-12-10");
        assertThat(fact.completionField()).isEqualTo(completionField);
        assertThat(fact.completedAt()).isNotNull();
        row.remove(completionField);
        assertThat(ReviewOaEvidence.parse(type,rows).completedAt()).isNull();
    }

    @Test void sharedInputIsCountedOnlyOnceAndEachSheetHasItsOwnDecision() {
        var task=task("BSCM04",1,4);
        var shared=List.of(task,task);
        for (long user:List.of(1L,2L,3L)) assertThat(score(true,user,shared)).isEqualByComparingTo("48");
        set(1,task,"0");
        assertThat(score(true,1,shared)).isEqualByComparingTo("55");
        for (long user:List.of(2L,3L)) assertThat(score(true,user,shared)).isEqualByComparingTo("48");
        assertThat(task.overdueDays()).isEqualTo(4);
        assertThat(scope(1,shared)).singleElement().satisfies(t->assertThat(t.changeId()).isEqualTo(7L));
    }

    @Test void rdNeverReceivesSupportBonusesAndLimitDoesNotReplaceFixedAmount() {
        var first=task("RD_TASK",1,4);
        var grown=task("RD_TASK",1,6);
        set(4,first,"1");
        assertThat(score(false,4,List.of(first))).isEqualByComparingTo("49");
        assertThat(score(false,5,List.of(first))).isEqualByComparingTo("48");
        assertThat(score(false,4,List.of(task("RD_TASK",1,1)))).isEqualByComparingTo("49.5");
        assertThat(ReviewAdjustmentDecision.limitReason(new BigDecimal("0.5"),BigDecimal.ONE)).contains("原扣分下降");
        assertThat(ReviewAdjustmentDecision.limitReason(BigDecimal.TEN,BigDecimal.ONE)).isNull();
        for (int repeat=0;repeat<3;repeat++) assertThat(score(false,4,List.of(grown))).isEqualByComparingTo("49");
        set(4,first,"0");
        assertThat(score(false,4,List.of(grown))).isEqualByComparingTo("50");
        set(4,first,null);
        assertThat(score(false,4,List.of(grown))).isEqualByComparingTo("47");
        assertThat(score(false,4,IntStream.range(0,60).mapToObj(i->task("RD_TASK",i,0)).toList()))
            .isEqualByComparingTo("50");
    }

    @Test void aDecisionCannotFollowAReassignmentOrAnotherWorkflowWithTheSameNumber() {
        var original=task("SER02",1,4);
        set(1,original,"0");
        var changed=ReviewTaskSelection.classify("SER02",original.sourceKey(),2L,"2","T",END.minusDays(4),
                END,"DONE",Set.of(2L),END);
        assertThat(score(true,1,List.of(changed))).isEqualByComparingTo("50");
        assertThat(score(true,2,List.of(changed))).isEqualByComparingTo("48");
        assertThat(score(true,1,List.of(task("COM04",1,4)))).isEqualByComparingTo("48");
        assertThat(score(true,1,List.of(original))).isEqualByComparingTo("55");
    }

    @Test void noOverdueBonusDependsOnEveryEffectiveDeduction() {
        assertThat(ReviewTemplates.lines("SUPPORT_MEMBER").getFirst().method())
                .contains("每单实扣均为零","全部免扣","恢复正扣分后撤销");
        var tasks=IntStream.range(0,35).mapToObj(i->task("COM04",i,i<2?2:0)).toList();
        assertThat(score(true,1,tasks)).isEqualByComparingTo("49");
        set(1,tasks.get(0),"0");
        assertThat(score(true,1,tasks)).isEqualByComparingTo("50");
        set(1,tasks.get(1),"0");
        assertThat(score(true,1,tasks)).isEqualByComparingTo("56");
        set(1,tasks.get(0),"0.01");
        assertThat(score(true,1,tasks)).isEqualByComparingTo("50.99");
        set(1,tasks.get(0),null);
        assertThat(score(true,1,tasks)).isEqualByComparingTo("50");
    }

    @ParameterizedTest
    @CsvSource({"0,50","1,55","30,55","34,55","35,56","40,57","54,59","55,60","66,60"})
    void bonusThresholds(int count,String expected) {
        var tasks=IntStream.range(0,count).mapToObj(i->task("SER02",i,0)).toList();
        assertThat(score(true,1,tasks)).isEqualByComparingTo(expected);
        assertThat(MonthlyReviewScorer.tasks(true,BigDecimal.ONE,tasks,true).score())
            .isEqualByComparingTo(count==0?"1":"2");
    }

    @Test void waiverIsAppliedBeforeTheSectionFloor() {
        var tasks=IntStream.range(0,4).mapToObj(i->task("SER01",i,30)).toList();
        assertThat(score(true,1,tasks)).isZero();
        set(1,tasks.get(0),"10");
        assertThat(score(true,1,tasks)).isZero();
        set(1,tasks.get(1),"9");
        assertThat(score(true,1,tasks)).isEqualByComparingTo("1");
    }

    @Test void anomaliesAndMissingDatesNeverGenerateBonusOrDeduction() {
        var noPlan=classified(null,END,END);
        var noCompletion=classified(END.minusDays(4),null,END);
        var tooEarly=classified(END.minusDays(39),END.minusDays(38),END);
        assertThat(noCompletion.state()).isEqualTo("PENDING");
        assertThat(List.of(noPlan,tooEarly)).extracting(Task::state).containsOnly("EXCLUDED");
        set(1,noCompletion,"0");
        var pending=scope(1,List.of(noCompletion));
        assertThat(pending.getFirst().changeId()).isNull();
        assertThat(MonthlyReviewScorer.adjustedTasks(true,BigDecimal.TEN,pending,true).score()).isNull();
        assertThat(score(true,1,List.of(noPlan))).isEqualByComparingTo("50");
    }

    @Test void monthUsesItsOwnDateRangeAndItsOwnDecisions() {
        var plan=LocalDate.of(2026,11,29);
        var done=LocalDate.of(2026,12,2);
        var november=classified(plan,done,plan.plusDays(1));
        var december=classified(plan,done,END);
        assertThat(november.overdueDays()).isEqualTo(1);
        assertThat(december.overdueDays()).isEqualTo(2);
        set(1,december,"0");
        assertThat(score(true,1,List.of(december))).isEqualByComparingTo("55");
        assertThat(MonthlyReviewScorer.tasks(true,BigDecimal.TEN,List.of(november),true).score())
            .isEqualByComparingTo("9.5");
    }

    @Test void parseRestoresAndTwoDecimalMaximum() {
        var cmd=JsonNodeFactory.instance.objectNode().put("operation","SET").put("fixedDeduction",0.25);
        assertThat(ReviewAdjustmentDecision.parse(cmd,BigDecimal.ONE)).isEqualByComparingTo("0.25");
        cmd.put("operation","RESTORE");
        assertThatThrownBy(()->ReviewAdjustmentDecision.parse(cmd,BigDecimal.ONE)).isInstanceOf(ApiException.class);
        cmd.remove("fixedDeduction");
        assertThat(ReviewAdjustmentDecision.parse(cmd,BigDecimal.ONE)).isNull();
        cmd.put("operation","SET");
        assertThatThrownBy(()->ReviewAdjustmentDecision.parse(cmd,BigDecimal.ONE)).isInstanceOf(ApiException.class);
    }

    @ParameterizedTest @ValueSource(strings={"null","true","\"0\"","0.001","-0.5","1.01"})
    void invalidDeductionsAreRejected(String value) throws Exception {
        var cmd=new com.fasterxml.jackson.databind.ObjectMapper().readTree("{\"operation\":\"SET\",\"fixedDeduction\":"+value+"}");
        assertThatThrownBy(()->ReviewAdjustmentDecision.parse(cmd,BigDecimal.ONE)).isInstanceOf(ApiException.class);
    }

    private void set(long user,Task task,String amount) {
        var key=new Key(user,task.indicator(),task.sourceType(),task.sourceKey());
        decisions.put(key,new ReviewAdjustmentDecision(7L,amount==null?null:new BigDecimal(amount)));
    }

    private Task classified(LocalDate plan,LocalDate done,LocalDate cutoff) {
        return ReviewTaskSelection.classify("SER01","1",1L,"1","OA",plan,done,"DONE",Set.of(1L),cutoff);
    }

    private Task task(String type,int index,int days) {
        Set<Long> owners="RD_TASK".equals(type)?Set.of(4L):Set.of(1L,2L);
        return ReviewTaskSelection.classify(type,"task-"+index,1L,"1","T",END.minusDays(days),END,"DONE",owners,END);
    }

    private List<ReviewTaskSelection.ScopedTask> scope(long user,List<Task> tasks) {
        return ReviewTaskSelection.adjusted(tasks,ReviewTemplates.members(user,ROLES),user,decisions);
    }

    private BigDecimal score(boolean support,long user,List<Task> tasks) {
        var weight=ReviewTemplates.lines(ROLES.get(user)).stream()
            .filter(r->r.indicator().equals(support?"SUPPORT":"RD")).findFirst().orElseThrow().weight();
        return MonthlyReviewScorer.adjustedTasks(support,BigDecimal.valueOf(weight),scope(user,tasks),true).score();
    }
}
