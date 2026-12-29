package com.prdmanage.module.performance;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
class ReviewAdjustmentHistoryContractTest extends ReviewAdjustmentEventFixture {
    private static final String HISTORY=BASE+"/history?revision=3&userId=9651002&indicator=";
    private static final String DETAIL=BASE+"/detail?revision=3&userId=9651002&indicator=";

    @Test void partiallyVisibleSupportRequiresTheOriginalObjectAtReadTime() throws Exception {
        db.update("""
            INSERT INTO t_presales_support(id,support_no,title,status,proposed_by,proposed_on,requirement_html,create_time,update_time)
            VALUES(9651081,'ADJ-PARTIAL','可见业务单','IN_PROGRESS',9651002,'2025-05-02','测试',NOW(),NOW())
            """);
        db.update("""
            INSERT INTO t_review_oa_fact(id,workflow_type,danh,source_id,run_id,observed_at,plan_on,digest,quality,owner_ids)
            VALUES(9651082,'SER01','A001',9651081,9651083,'2025-05-06','2025-05-02','sample','WORKING','[9651002]')
            """);
        task(9651084,"SER01","A001","INCLUDED",2);
        task(9651085,"BSCM04","A001","INCLUDED",2);
        db.update("UPDATE t_review_input SET fact_id=9651082 WHERE id=9651084");
        db.update("""
            INSERT INTO t_review_adjustment_change(id,month,user_id,indicator,source_type,source_key,operation,origin,
              actor_id,request_id,from_revision,to_revision,cutoff_date,rule_version,fixed_deduction,description,before_value,after_value)
            VALUES(9651086,'2025-05-01',9651002,'SUPPORT','SER01','A001','SET','LIST',9651001,'partial',
              2,3,'2025-05-31','1',0,'部分权限核定',JSON_OBJECT('present',true,'total',91,'score',49),
              JSON_OBJECT('present',true,'total',97,'score',55,'bonus',5,'deduction',0))
            """);
        db.update("UPDATE t_review_task SET adjustment_change_id=9651086,effective_deduction=0 WHERE input_id=9651084");
        authenticate(LEAD);
        grant("PRESALES_SUPPORT","SELF");
        String list=BASE+"?indicator=SUPPORT";
        String row=DETAIL+"SUPPORT&inputId=9651084";
        String history=HISTORY+"SUPPORT&changeId=9651086";
        assertThat(read(list).at("/page/total").asInt()).isOne();
        assertThat(read(row).path("description").asText()).isEqualTo("部分权限核定");
        assertThat(read(row).at("/afterValue/score").isNull()).isTrue();
        assertThat(read(history).at("/items/0/afterValue/bonus").isNull()).isTrue();
        reject(DETAIL+"SUPPORT&sourceType=BSCM04&sourceKey=A001",404);
        db.update("UPDATE t_presales_support SET proposed_by=9651004 WHERE id=9651081");
        assertThat(read(list).at("/page/total").asInt()).isZero();
        reject(row,404);
        reject(history,404);
        assertThat(read(HISTORY+"SUPPORT").path("total").asInt()).isZero();
    }

    @Test void listReplacingConfirmedZeroShowsOneImpactForBothAuditRows() throws Exception {
        refresh();
        submit(OWNER,group("STANDARD"),200);
        String key=add(OWNER,"STANDARD",item("VIOLATION",1),true);
        String history=HISTORY.replace("revision=3","revision="+revision())+"STANDARD";
        var page=read(history);
        // The earlier confirmation and both parts of the replacement remain auditable.
        assertThat(page.path("total").asInt()).isEqualTo(3);
        var added=page.at("/items/0");
        var cleared=page.at("/items/1");
        assertThat(added.path("operation").asText()).isEqualTo("ADD");
        assertThat(cleared.path("operation").asText()).isEqualTo("CLEAR_ZERO");
        assertThat(cleared.path("toRevision")).isEqualTo(added.path("toRevision"));
        assertThat(cleared.at("/beforeValue/kind").asText()).isEqualTo("ZERO");
        assertThat(added.at("/beforeValue/score").asInt()).isEqualTo(10);
        assertThat(added.at("/beforeValue/total").asInt()).isEqualTo(100);
        var sheet=read("/api/performance/reviews/2025-05/users/"+OWNER+"?revision="+revision());
        assertThat(added.at("/afterValue/score").asInt()).isEqualTo(7).isEqualTo(sheet.at("/scores/STANDARD").asInt());
        assertThat(added.at("/afterValue/total").asInt()).isEqualTo(97).isEqualTo(sheet.path("total").asInt());
        for (String field:new String[]{"beforeValue","afterValue"}) {
            assertThat(cleared.path(field).path("score").isNull()).isTrue();
            assertThat(cleared.path(field).path("total").isNull()).isTrue();
        }
        assertThat(read(history+"&eventKey="+key).at("/items/0")).isEqualTo(added);
        // Push ADD to the end of page one, with CLEAR_ZERO on page two.
        for (int i=2;i<=10;i++) edit(OWNER,"STANDARD",key,item("VIOLATION",i));
        String latest=HISTORY.replace("revision=3","revision="+revision())+"STANDARD";
        assertThat(read(latest).at("/items/9")).isEqualTo(added);
        assertThat(read(latest+"&pageNum=2").at("/items/0")).isEqualTo(cleared);
        authenticate(LEAD);
        var restricted=read(latest);
        assertThat(restricted.at("/items/9/afterValue/score").asInt()).isEqualTo(7);
        assertThat(restricted.at("/items/9/afterValue/total").isNull()).isTrue();
        assertThat(read(latest+"&pageNum=2").at("/items/0/afterValue/score").isNull()).isTrue();
        authenticate(ADMIN);
        for (int i=11;i<=13;i++) edit(OWNER,"STANDARD",key,item("VIOLATION",i));
        String anchor=HISTORY.replace("revision=3","revision="+revision())+"STANDARD&changeId="+added.path("changeId").asText();
        assertThat(read(anchor).path("pageNum").asInt()).isOne();
        var focused=read(anchor+"&focus=true");
        assertThat(focused.path("pageNum").asInt()).isEqualTo(2);
        assertThat(focused.at("/items/2")).isEqualTo(added);
        assertThat(read(anchor+"&pageNum=2")).isEqualTo(focused);
        db.update("DELETE FROM t_role_permission WHERE role_id=9651012");
        authenticate(LEAD);
        reject(anchor+"&focus=true",404);
    }

    @Test void groupImpactOccursOnceEvenWhenHistorySpansPages() throws Exception {
        for (int i=0;i<12;i++) event("batch-"+i,"STANDARD","VIOLATION");
        db.update("""
            INSERT INTO t_review_adjustment_change(month,user_id,indicator,event_key,operation,origin,actor_id,
              request_id,from_revision,to_revision,cutoff_date,rule_version,description,before_value,after_value)
            SELECT '2025-05-01',9651002,'STANDARD',event_key,'ADD','SHEET',9651002,'group',
              2,3,'2025-05-31','1','整组新增',JSON_OBJECT('present',false,'score',10,'total',93),
              JSON_OBJECT('present',true,'signedPoints',-3,'score',0,'total',83,'baselineScore',10,'baselineTotal',93)
            FROM t_review_event WHERE sheet_id=9651002
            """);
        var page=read(HISTORY+"STANDARD");
        assertThat(page.path("total").asInt()).isEqualTo(12);
        assertThat(page.at("/items/0/afterValue/total").asInt()).isEqualTo(83);
        assertThat(page.at("/items/1/afterValue/total").isNull()).isTrue();
        var next=read(HISTORY+"STANDARD&pageNum=2");
        assertThat(next.path("items").size()).isEqualTo(2);
        assertThat(next.at("/items/0/afterValue/baselineScore").isNull()).isTrue();
        var key=next.at("/items/0/eventKey").asText();
        var selected=read(HISTORY+"STANDARD&eventKey="+key);
        assertThat(selected.path("total").asInt()).isOne();
        assertThat(selected.at("/items/0/afterValue/baselineTotal").asInt()).isEqualTo(93);
    }

    @Test void rdHistoryAfterTaskExitUsesItsOwnCutoffAndKeepsAbsentBusinessNumbersNull() throws Exception {
        task(9651061,"RD_TASK","901","INCLUDED",3);
        task(9651062,"RD_TASK","902","INCLUDED",2);
        db.update("UPDATE t_review_input SET completed_on=NULL,business_no='RD-0001' WHERE id=9651061");
        db.update("""
            INSERT INTO t_review_adjustment_change(id,month,user_id,indicator,source_type,source_key,operation,origin,
              actor_id,request_id,from_revision,to_revision,cutoff_date,rule_version,fixed_deduction,description)
            SELECT i.id,i.month,9651002,'RD',i.source_type,i.source_key,'SET','LIST',9651001,CONCAT('rd-',i.id),
              2,3,'2025-05-05','1',0,'复核'
            FROM t_review_input i WHERE id IN (9651061,9651062)
            """);
        db.update("UPDATE t_review_period SET revision=4 WHERE month='2025-05-01'");
        db.update("""
            INSERT INTO t_review_sheet(id,month,user_id,role_id,revision,state)
            VALUES(9651098,'2025-05-01',9651002,-102,4,'PENDING')
            """);
        String history=HISTORY.replace("revision=3","revision=4")+"RD";
        var row=read(history+"&changeId=9651061").at("/items/0");
        assertThat(read(history+"&sourceType=RD_TASK&sourceKey=901").at("/items/0")).isEqualTo(row);
        reject(history+"&inputId=9651061",404);
        assertThat(row.path("businessNo").asText()).isEqualTo("RD-0001");
        assertThat(row.path("plannedOn").asText()).isEqualTo("2025-05-02");
        assertThat(row.path("completedOn").isNull()).isTrue();
        assertThat(row.path("cutoffDate").asText()).isEqualTo("2025-05-05");
        assertThat(row.path("overdueStart").asText()).isEqualTo("2025-05-03");
        assertThat(row.path("overdueEnd").asText()).isEqualTo("2025-05-05");
        assertThat(row.path("overdueDays").asInt()).isEqualTo(3);
        assertThat(read(history+"&changeId=9651062").at("/items/0/businessNo").isNull()).isTrue();
        authenticate(LEAD);
        assertThat(read(history).path("total").asInt()).isZero();
        reject(history+"&changeId=9651061",404);
        reject(history+"&sourceType=RD_TASK&sourceKey=901",404);
        reject(history+"&sourceType=RD_TASK&sourceKey=999",404);
    }

    @Test void sheetBatchLookupIsolatesRemovedAndAddedEventsEvenAfterAnotherSave() throws Exception {
        refresh();
        String prior=add(OWNER,"STANDARD",item("VIOLATION",1),false);
        var swap=group("STANDARD",item("VIOLATION",1).put("eventKey","corrected").put("description","补录依据"));
        swap.withArray("removalReasons").addObject().put("eventKey",prior).put("reason","撤销旧依据");
        var receipt=submit(OWNER,swap,200);
        String batch="&batchRevision="+receipt.path("revision").asText();
        edit(OWNER,"STANDARD","corrected",item("VIOLATION",2));
        String history=HISTORY.replace("revision=3","revision="+revision())+"STANDARD";
        assertThat(read(history).path("total").asInt()).isEqualTo(4);
        var page=read(history+batch);
        assertThat(page.path("total").asInt()).isEqualTo(2);
        var added=page.at("/items/0");
        assertThat(added.path("operation").asText()).isEqualTo("ADD");
        assertThat(added.at("/afterValue/baselineScore").asInt()).isEqualTo(7);
        assertThat(added.at("/afterValue/score").asInt()).isEqualTo(7);
        var removed=page.at("/items/1");
        assertThat(removed.path("eventKey").asText()).isEqualTo(prior);
        assertThat(removed.path("description").asText()).isEqualTo("撤销旧依据");
        assertThat(removed.at("/afterValue/total").isNull()).isTrue();
        assertThat(read(history+"&batchRevision=1").path("total").asInt()).isZero();
        reject(history+batch+"&eventKey=corrected",422);
        reject(history.replace("STANDARD","SUPPORT")+batch,422);
        reject(history.replace("revision="+revision(),"revision=3")+batch,409);
        authenticate(LEAD);
        assertThat(read(history+batch).at("/items/0/afterValue/baselineTotal").isNull()).isTrue();
    }

    @Test void changeIdCannotCrossWorkflowsOrResurrectRevokedSources() throws Exception {
        task(9651051,"SER01","0001","INCLUDED",2);
        task(9651052,"BSCM04","0001","INCLUDED",2);
        db.update("""
            INSERT INTO t_review_adjustment_change(id,month,user_id,indicator,source_type,source_key,operation,origin,
              actor_id,request_id,from_revision,to_revision,cutoff_date,rule_version,fixed_deduction,description,before_value,after_value)
            SELECT i.id,i.month,9651002,'SUPPORT',i.source_type,i.source_key,'SET','LIST',9651002,CONCAT('req',i.id),
              2,3,'2025-05-31','1',0,'核定',JSON_OBJECT('present',true,'total',91,'score',49),
              JSON_OBJECT('present',true,'total',97,'score',55)
            FROM t_review_input i WHERE id IN (9651051,9651052)
            """);
        db.update("UPDATE t_review_task SET adjustment_change_id=input_id,effective_deduction=0 WHERE sheet_id=9651002");
        var target=HISTORY+"SUPPORT&changeId=9651051";
        var focused=read(target+"&focus=true").at("/items/0");
        assertThat(focused.path("userId").asText()).isEqualTo(Long.toString(LEAD.id()));
        assertThat(focused.path("displayName").asText()).isEqualTo("同名员工");
        assertThat(focused.path("userNo").asText()).isEqualTo(LEAD.userNo());
        assertThat(read(HISTORY+"SUPPORT").path("total").asInt()).isEqualTo(2);
        assertThat(read(target).path("total").asInt()).isEqualTo(1);
        assertThat(read(HISTORY+"SUPPORT&inputId=9651051")).isEqualTo(read(target));
        assertThat(read(HISTORY+"SUPPORT&sourceType=SER01&sourceKey=0001")).isEqualTo(read(target));
        assertThat(read(HISTORY+"SUPPORT&sourceType=BSCM04&sourceKey=0001")).isNotEqualTo(read(target));
        assertThat(read(DETAIL+"SUPPORT&changeId=9651051").path("effectiveDeduction").decimalValue()).isZero();
        reject(HISTORY+"RD&changeId=9651051",404);
        reject(target.replace("9651002",MEMBER),404);
        authenticate(LEAD);
        assertThat(read(HISTORY+"SUPPORT").path("total").asInt()).isZero();
        reject(target,404);
        reject(target+"&focus=true",404);
        reject(DETAIL+"SUPPORT&changeId=9651051",404);
        grant("PRESALES_SUPPORT","ALL");
        grant("ISSUE","ALL");
        assertThat(read(target).at("/items/0/afterValue/score").asInt()).isEqualTo(55);
        assertThat(read(target).at("/items/0/afterValue/total").isNull()).isTrue();
        db.update("UPDATE t_review_period SET revision=4 WHERE month='2025-05-01'");
        db.update("""
            INSERT INTO t_review_sheet(id,month,user_id,role_id,revision,state)
            VALUES(9651098,'2025-05-01',9651002,-102,4,'PENDING')
            """);
        String later=target.replace("revision=3","revision=4");
        assertThat(read(later).path("total").asInt()).isEqualTo(1);
        assertThat(read(BASE+"?indicator=SUPPORT").at("/page/total").asInt()).isZero();
        reject(target,409);
        db.update("DELETE FROM t_role_permission WHERE role_id=9651012 AND module_code='PRESALES_SUPPORT'");
        reject(later,404);
    }

    @Test void deletedManagementRetainsPriorRoleAndDeltaAfterPromotion() throws Exception {
        db.update("""
            INSERT INTO t_review_sheet(id,month,user_id,role_id,revision,state)
            VALUES(9651099,'2025-05-01',9651002,-101,2,'PENDING')
            """);
        db.update("""
            INSERT INTO t_review_event(sheet_id,event_key,indicator,kind,quantity,status)
            VALUES(9651099,'former','MANAGEMENT','VIOLATION',1,'VERIFIED')
            """);
        db.update("""
            INSERT INTO t_review_adjustment_change(id,month,user_id,indicator,event_key,operation,origin,actor_id,
              request_id,from_revision,to_revision,cutoff_date,rule_version,description,before_value,after_value)
            VALUES(9651090,'2025-05-01',9651002,'MANAGEMENT','former','REMOVE','LIST',9651001,'remove-management',
              2,3,'2025-05-31','1','撤销原因',JSON_OBJECT('present',true,'eventKey','former','signedPoints',-2),
              JSON_OBJECT('present',false))
            """);
        authenticate(ADMIN);
        for (var row:java.util.List.of(read(DETAIL+"MANAGEMENT&changeId=9651090"),
                read(HISTORY+"MANAGEMENT").at("/items/0"))) {
            assertThat(row.required("roleCode").asText()).isEqualTo("SUPPORT_MEMBER");
            assertThat(row.required("scoringMode").asText()).isEqualTo("RECORD_ONLY");
            assertThat(row.at("/beforeValue/signedPoints").isNull()).isTrue();
            assertThat(row.required("scoreDelta").asInt(-1)).isZero();
            assertThat(row.required("totalDelta").asInt(-1)).isZero();
        }
    }

    @Test void deletionSummaryUsesOriginalEvidenceAndRedactsBatchTotals() throws Exception {
        db.update("""
            INSERT INTO t_review_sheet(id,month,user_id,role_id,revision,state)
            VALUES(9651099,'2025-05-01',9651002,-102,2,'PENDING')
            """);
        db.update("""
            INSERT INTO t_review_event(sheet_id,event_key,indicator,kind,quantity,status)
            VALUES(9651099,'gone','STANDARD','VIOLATION',1,'VERIFIED')
            """);
        db.update("""
            INSERT INTO t_review_adjustment_change(id,month,user_id,indicator,event_key,operation,origin,actor_id,
              request_id,from_revision,to_revision,cutoff_date,rule_version,description,before_value,after_value)
            VALUES(9651090,'2025-05-01',9651002,'STANDARD','gone','REMOVE','LIST',9651002,'remove',
              2,3,'2025-05-31','1','撤销原因',JSON_OBJECT('present',true,'eventKey','gone','evidenceRef','原凭证',
              'signedPoints',-3,'score',7,'total',90),JSON_OBJECT('present',false,'score',10,'total',93))
            """);
        authenticate(LEAD);
        String removed=DETAIL+"STANDARD&changeId=9651090";
        assertThat(read(removed).path("deleted").asBoolean()).isTrue();
        assertThat(read(removed).at("/beforeValue/evidenceRef").asText()).isEqualTo("原凭证");
        var page=read(HISTORY+"STANDARD");
        assertThat(page.path("total").asInt()).isEqualTo(1);
        assertThat(page.at("/items/0/afterValue/score").asInt()).isEqualTo(10);
        assertThat(page.at("/items/0/afterValue/total").isNull()).isTrue();
        assertThat(read(HISTORY+"STANDARD&eventKey=gone")).isEqualTo(page);
        reject(HISTORY+"STANDARD&eventKey=missing",404);
        reject(DETAIL+"STANDARD&eventKey=gone",404);
        reject(removed.replace("revision=3","revision=2"),409);
    }
}
