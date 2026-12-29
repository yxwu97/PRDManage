package com.prdmanage.module.performance;

import static com.prdmanage.module.performance.review.MonthlyReviewScorer.*;
import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.module.performance.review.ReviewOaEvidence;
import com.prdmanage.module.performance.review.ReviewTaskSelection;
import com.prdmanage.module.performance.review.ReviewTemplates;
import com.prdmanage.module.performance.review.ReviewTaskSelection.Task;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MonthlyReviewScorerTest {
    static final LocalDate END = LocalDate.of(2026, 12, 31);
    static final BigDecimal BASE = BigDecimal.valueOf(50);

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"SER01","SER02"})
    void expectedDatesDistinguishVolumeFromTimeliness(String flow) {
        for (var people:List.of(Set.of(1L),Set.of(1L,2L))) {
            for (int scenario=0;scenario<5;scenario++) {
                var plan=scenario==0?END:scenario<=2?END.minusDays(2):null;
                var done=scenario==2||scenario==4?null:END;
                var item=sample(flow,0,plan,done);
                var scoped=ReviewTaskSelection.scope(List.of(item,item),people);
                assertThat(scoped).hasSize(1);
                var score=tasks(true,BASE,scoped,true);
                assertThat(score.deduction()).isEqualByComparingTo(scenario==1||scenario==2?"1":"0");
                assertThat(score.bonus()).isEqualByComparingTo(scenario==0?"5":"0");
            }
            for (int completed:new int[]{34,20}) {
                var samples=IntStream.range(0,35).mapToObj(i->sample(flow,i,
                    completed==34&&i<34?END:null,i<completed?END:null)).toList();
                var scoped=ReviewTaskSelection.scope(samples,people);
                assertThat(scoped).hasSize(35);
                assertThat(scoped.stream().filter(t->t.completedOn()!=null).count()).isEqualTo(completed);
                assertThat(tasks(true,BASE,scoped,true).bonus()).isEqualByComparingTo(completed==34?"6":"1");
            }
            assertThat(tasks(true,BASE,List.of(),true).bonus()).isZero();
        }
    }

    private Task sample(String flow,long id,LocalDate plan,LocalDate done) {
        return new Task(flow,"S"+id,id,"v","样本",plan,done,"INCLUDED",null,Set.of(1L,2L),
                plan==null?0:Math.toIntExact((done==null?END:done).toEpochDay()-plan.toEpochDay()),"S"+id);
    }

    @ParameterizedTest
    @CsvSource({
        "COM04,02任务确认与处理,03检查确认,JIHUAWCRQ,TJRQ02",
        "BSAL05,06软件处理,07软件归档,JIHRJDZRQ,TIJSJ",
        "BSAL05,06软件处理,08到货验收,JIHRJDZRQ,TIJSJ",
        "BSCM04,04问题处理,05归档确认,YUJWCRQ,SHIJWCRQ",
        "SER01,05D工程师处理,06任务关闭,SHENQRQ,TJRQ05D",
        "SER02,05工程师现场处理,08任务关闭审批,SHENQRQ,TJRQ05"
    })
    void selectsOnlyDesignatedFields(String type, String working, String done, String plan, String end) {
        var rows = JsonNodeFactory.instance.arrayNode();
        var row = rows.addObject().put("nodename",working).put(plan, plan.equals("SHENQRQ") ? "2026-11-28" : "2026-12-05")
                .put(end, "2026-12-05T16:00:00Z").put("GUIDRQ", "2026-12-10");
        var evidence = ReviewOaEvidence.parse(type, rows);
        assertThat(evidence.quality()).isEqualTo("WORKING");
        assertThat(evidence.planOn()).isEqualTo("2026-12-05");
        assertThat(evidence.completedAt()).isNull();
        for (var node : List.of(done, "00结束")) {
            row.put("nodename", node);
            var finished = ReviewOaEvidence.parse(type, rows);
            assertThat(finished.quality()).isEqualTo("DONE");
            assertThat(finished.completedOn()).isEqualTo("2026-12-06");
        }
        row.remove(end);
        assertThat(ReviewOaEvidence.parse(type, rows).completedAt()).isNull();
        row.put("nodename","01申请");
        assertThat(ReviewOaEvidence.parse(type, rows).quality()).isEqualTo("UNASSIGNED");
        rows.addObject().put("NODENAME", done);
        assertThat(ReviewOaEvidence.parse(type, rows).quality()).isEqualTo("CONFLICT");
    }

    private Task sample(int index, int days) {
        return new Task("SER01", "" + index, 1L, "1", "测试", END.minusDays(days), null,
                "INCLUDED", "WORKING", Set.of(1L,2L), days,""+index);
    }

    @ParameterizedTest
    @CsvSource({"30,0","34,0","35,1","54,4","55,5","60,5"})
    void awardsCountAndTimelinessOnce(int count, int bonus) {
        var all = IntStream.range(0,count).mapToObj(i->sample(i,0)).toList();
        assertThat(tasks(true,BASE,all,true).score()).isEqualByComparingTo(""+(55+bonus));
        assertThat(tasks(false,BASE,all,true).score()).isEqualByComparingTo(BASE);
        assertThat(tasks(true,BASE,all,false).score()).isNull();
    }

    @Test void apportionsOverdueAndChecksStatusAndMissingDates() {
        var plan = LocalDate.of(2026,11,28);
        var done = LocalDate.of(2026,12,3);
        for (String type : List.of("RD_TASK","COM04")) {
            var november = task(type,plan,done,"DONE",plan.withDayOfMonth(30));
            assertThat(november.overdueDays()).isEqualTo(2);
            assertThat(november.completedOn()).isNull();
            var december = task(type,plan,done,"DONE",END);
            assertThat(december.overdueDays()).isEqualTo(3);
            assertThat(task(type,plan,null,"DONE",END).state()).isEqualTo("PENDING");
            assertThat(task(type,null,null,"DONE",END).state()).isEqualTo("EXCLUDED");
            assertThat(task(type,plan,plan,"DONE",END).state()).isEqualTo("EXCLUDED");
            assertThat(task(type,plan,plan,"WORKING",END).overdueDays()).isEqualTo(31);
            assertThat(task(type,plan,done,"UNASSIGNED",END).state()).isEqualTo("EXCLUDED");
        }
    }

    private Task task(String type, LocalDate plan, LocalDate done, String status, LocalDate cutoff) {
        return ReviewTaskSelection.classify(type,"1",null,"1","测试",plan,done,status,Set.of(1L),cutoff);
    }

    @Test void sharedTasksCountOnlyOnceAndScoresNeverNegative() {
        var shared = sample(1,2);
        for(var group : List.of(Set.of(1L), Set.of(2L), Set.of(1L,2L))) {
            var selected = ReviewTaskSelection.scope(List.of(shared,shared),group);
            assertThat(selected).hasSize(1);
            assertThat(tasks(true,BASE,selected,true).score()).isEqualByComparingTo("49");
        }
        assertThat(tasks(true,BASE,List.of(),true).score()).isEqualByComparingTo(BASE);
        assertThat(tasks(true,BASE,List.of(sample(1,102)),true).score()).isZero();
        var forty = IntStream.range(0,40).mapToObj(i->sample(i,i<2 ? i+1 : 0)).toList();
        assertThat(tasks(true,BASE,forty,true).score()).isEqualByComparingTo("50.5");
    }

    @Test void eachLeadCountsTheSameMembersAndOnlyTheirOwnSoloWork() {
        for (String group:List.of("SUPPORT","RD")) {
            var roles=java.util.Map.of(1L,group+"_LEAD",2L,group+"_LEAD",3L,group+"_MEMBER",4L,group+"_MEMBER");
            for (String type:List.of("COM04","RD_TASK")) {
                var pool=new java.util.ArrayList<Task>();
                for (var owners:List.of(Set.of(1L),Set.of(2L),Set.of(1L,3L),Set.of(4L),Set.of(5L))) {
                    pool.add(ReviewTaskSelection.classify(type,"key"+pool.size(),null,"v","测试任务",
                        END.minusDays(owners.size()==2?2:0),END,"DONE",owners,END));
                }
                for (long lead:List.of(1L,2L)) {
                    var team=com.prdmanage.module.performance.review.ReviewTemplates.members(lead,roles);
                    var chosen=ReviewTaskSelection.scope(pool,team);
                    assertThat(chosen).extracting(Task::sourceKey).containsExactlyInAnyOrder("key"+(lead-1),"key2","key3");
                    assertThat(tasks(type.equals("COM04"),BASE,chosen,true).deduction()).isEqualByComparingTo("1");
                }
            }
        }
    }

    @Test void excludesMissingPlanBeforeGivingVolumeAndTimelinessBonuses() {
        var missing=ReviewTaskSelection.classify("COM04","other",null,"1","无计划日",null,END,"DONE",Set.of(1L),END);
        var valid=new java.util.ArrayList<>(IntStream.range(0,34).mapToObj(i->sample(i,0)).toList());
        valid.add(missing);
        assertThat(tasks(true,BASE,valid,true).bonus()).isEqualByComparingTo("5");
        for (int points:List.of(20,50)) {
            var base=BigDecimal.valueOf(points);
            assertThat(tasks(true,base,List.of(missing),true).score()).isEqualByComparingTo(base);
            assertThat(tasks(true,base,List.of(sample(1,0)),true).score()).isEqualByComparingTo(base.add(BigDecimal.valueOf(5)));
        }
    }

    @Test void transferReweightsWholeMonthAndKeepsEachLeadsOwnDeductions() {
        var roles=new java.util.HashMap<Long,String>();
        roles.put(1L,"SUPPORT_MEMBER");
        roles.put(2L,"SUPPORT_MEMBER");
        roles.put(3L,"SUPPORT_LEAD");
        roles.put(4L,"SUPPORT_LEAD");
        roles.put(5L,"RD_LEAD");
        roles.put(6L,"RD_LEAD");
        var shared=sample(1,2);
        var solo=ReviewTaskSelection.classify("SER01","2",null,"1","个人任务",END.minusDays(2),END,"DONE",Set.of(1L),END);
        var all=List.of(shared,shared,solo);
        var personal=new com.prdmanage.module.performance.review.ReviewAdjustmentDecision.Key(1,"SUPPORT","SER01","1");
        var fixed=new com.prdmanage.module.performance.review.ReviewAdjustmentDecision(71L,BigDecimal.ZERO);
        var restored=new com.prdmanage.module.performance.review.ReviewAdjustmentDecision(72L,null);
        assertThat(ReviewTemplates.lines("SUPPORT_MEMBER").getFirst().weight()).isEqualTo(50);
        roles.put(1L,"RD_MEMBER");
        assertThat(ReviewTemplates.lines(roles.get(1L)).getFirst().weight()).isEqualTo(20);
        assertThat(ReviewTemplates.lines(roles.get(1L)).get(1).weight()).isEqualTo(50);
        assertThat(ReviewTemplates.lines(null)).isEmpty();
        for(long lead:List.of(3L,4L,5L,6L)) {
            var chosen=ReviewTaskSelection.adjusted(all,ReviewTemplates.members(lead,roles),lead,java.util.Map.of(personal,fixed));
            assertThat(chosen).hasSize(lead<5?1:2).allSatisfy(t->{
                assertThat(t.changeId()).isNull();
                assertThat(t.effectiveDeduction()).isEqualByComparingTo("1");
            });
        }
        for(var decision:List.of(fixed,restored)) {
            var applied=ReviewTaskSelection.adjusted(all,Set.of(1L),1L,java.util.Map.of(personal,decision)).getFirst();
            assertThat(applied.changeId()).isEqualTo(decision.changeId());
            assertThat(applied.effectiveDeduction()).isEqualByComparingTo(decision==fixed?"0":"1");
        }
    }

    @Test void eventsAndLimits() {
        var base = BigDecimal.valueOf(5);
        assertThat(manual("STANDARD",BASE,List.of(new Event("VIOLATION",2,null)),false).score()).isEqualByComparingTo("44");
        assertThat(manual("MANAGEMENT",base,List.of(new Event("VIOLATION",1,null)),false).score()).isEqualByComparingTo("3");
        assertThat(manual("TRAINING",base,List.of(new Event("EXTRA",3,null)),false).score()).isEqualByComparingTo("10");
        var complaints = List.of(new Event("GENERAL",1,null),new Event("SERIOUS",1,null),
                new Event("MAJOR",1,null),new Event("PRAISE",1,BigDecimal.valueOf(4)));
        assertThat(manual("CUSTOMER",base,complaints,false).score()).isEqualByComparingTo("1");
        assertThat(manual("CUSTOMER",base,List.of(),false).score()).isNull();
        assertThat(manual("CUSTOMER",base,List.of(),true).score()).isEqualByComparingTo(base);
        var proposal = new Event("PROPOSAL",1,base);
        assertThat(manual("PROPOSAL",BigDecimal.ZERO,List.of(proposal),false).score()).isEqualByComparingTo("5");
        assertThatThrownBy(()->manual("PROPOSAL",base,List.of(proposal,proposal),false)).isInstanceOf(RuntimeException.class);
    }
}
