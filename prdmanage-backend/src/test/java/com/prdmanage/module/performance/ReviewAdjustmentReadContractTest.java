package com.prdmanage.module.performance;

import static org.assertj.core.api.Assertions.assertThat;

import com.prdmanage.common.BusinessClock;
import java.time.YearMonth;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
class ReviewAdjustmentReadContractTest extends ReviewAdjustmentFixture {
    @Test void noDateOrNoOverdueDayDoesNotBecomeAnEditableDeduction() throws Exception {
        task(9651096,"SER01","ZERO","INCLUDED",0);
        db.update("UPDATE t_review_input SET planned_on=NULL,reason='OA 未提供预计完成日期，不判延期' WHERE id=9651096");
        String query="?revision=3&indicator=SUPPORT&userId="+LEAD.id();
        assertThat(read(BASE+query).at("/page/total").asInt(-1)).isZero();
        reject(BASE+"/detail"+query+"&inputId=9651096",404);
    }

    @Test void originalReadScopeSurvivesTransferWithoutGrantingEditorOrWrites() throws Exception {
        authenticate(LEAD);
        pendingTransfer();
        String path="?userId="+MEMBER;
        assertThat(read(BASE+path).required("allowedCreates").isEmpty()).isTrue();
        assertThat(read(BASE+"/people"+path).at("/items/0/actions").isEmpty()).isTrue();
        assertThat(read("/api/performance/reviews/2025-05/users/"+MEMBER+"?revision=3")
                .required("adjustmentActions").isEmpty()).isTrue();
        reject(BASE+"/editor-context"+path+"&indicator=TRAINING&revision=3",403);
        db.update("DELETE FROM t_role_permission WHERE role_id=9651012 AND module_code='PERFORMANCE_ADJUSTMENT'");
        reject(BASE+path,404);
        reject(BASE+"/detail"+path+"&indicator=TRAINING&revision=3&eventKey=hidden",404);
        reject(BASE+"/history"+path+"&indicator=TRAINING&revision=3",404);
        // The future assignment cannot affect an already reconciled previous month.
        db.update("UPDATE t_review_refresh SET applied_role_seq=role_seq WHERE month='2025-05-01'");
        assertThat(read(BASE+"/people"+path).required("total").asInt()).isOne();
    }

    @Autowired BusinessClock clock;

    @Test void formerLeadGroupTaskHistoryRequiresIndependentAccessAfterDemotion() throws Exception {
        db.update("""
            INSERT INTO t_review_sheet(id,month,user_id,role_id,revision,state)
            VALUES(9651099,'2025-05-01',?,-104,2,'PENDING')
            """,MEMBER);
        db.update("""
            INSERT INTO t_review_input(id,month,revision,source_type,source_key,state,overdue_days)
            VALUES(9651098,'2025-05-01',2,'RD_TASK','7654','INCLUDED',1)
            """);
        db.update("INSERT INTO t_review_task(sheet_id,indicator,input_id,scope_reason) VALUES(9651099,'RD',9651098,'GROUP')");
        db.update("""
            INSERT INTO t_review_adjustment_change(id,month,user_id,indicator,source_type,source_key,operation,origin,
              actor_id,request_id,from_revision,to_revision,cutoff_date,rule_version,fixed_deduction,description)
            VALUES(9651097,'2025-05-01',?,'RD','RD_TASK','7654','SET','LIST',9651001,'old-group',
              1,2,'2025-05-05','1',0,'原组任务')
            """,MEMBER);
        task(9651096,"RD_TASK","7654","INCLUDED",2);
        db.update("UPDATE t_review_task SET sheet_id=?,adjustment_change_id=9651097,effective_deduction=0 WHERE input_id=9651096",MEMBER);
        db.update("""
            UPDATE t_review_adjustment_change SET before_value=JSON_OBJECT('score',19,'total',99),
                after_value=JSON_OBJECT('score',20,'total',100) WHERE id=9651097
            """);
        String params="?userId="+MEMBER+"&indicator=RD&revision=3";
        String path=BASE+"/history"+params;
        String detail=BASE+"/detail"+params+"&inputId=9651096";
        String search=BASE+params+"&q=原组任务";
        authenticate(LEAD);
        assertThat(read(path).required("total").asInt(-1)).isZero();
        reject(path+"&changeId=9651097",404);
        for(var row:java.util.List.of(read(BASE+params).at("/page/items/0"),read(detail))) {
            assertThat(row.required("originalDeduction").asDouble()).isEqualTo(1);
            assertThat(row.required("effectiveDeduction").asDouble(-1)).isZero();
            assertThat(row.required("fixedDeduction").asDouble(-1)).isZero();
            for(String field:java.util.List.of("description","changeId","changedByName","changedAt","fromRevision",
                    "toRevision","beforeValue","afterValue","scoreDelta","totalDelta","operation","origin"))
                assertThat(row.hasNonNull(field)).as(field).isFalse();
        }
        assertThat(read(search).at("/page/total").asInt(-1)).isZero();
        authenticate(ADMIN);
        assertThat(read(search).at("/page/total").asInt()).isOne();
        assertThat(read(detail).path("changeId").asText()).isEqualTo("9651097");
        authenticate(LEAD);
        // A later authorized edit embeds the previous explanation in its before snapshot.
        db.update("UPDATE t_review_task SET adjustment_change_id=9651097 WHERE input_id=9651098");
        db.update("""
            INSERT INTO t_review_adjustment_change(id,month,user_id,indicator,source_type,source_key,operation,origin,
              actor_id,request_id,from_revision,to_revision,cutoff_date,rule_version,fixed_deduction,description,before_value)
            VALUES(9651095,'2025-05-01',?,'RD','RD_TASK','7654','SET','LIST',9651001,'new-personal',
              2,3,'2025-05-05','1',0,'个人核定',JSON_OBJECT('description','原组任务','effectiveDeduction',0))
            """,MEMBER);
        db.update("UPDATE t_review_task SET adjustment_change_id=9651095 WHERE input_id=9651096");
        assertThat(read(detail).path("description").asText()).isEqualTo("个人核定");
        assertThat(read(detail).toString()).doesNotContain("原组任务");
        assertThat(read(path).toString()).doesNotContain("原组任务");
        grant("RD_TASK","ALL");
        for(var actor:java.util.List.of(LEAD,ADMIN)) {
            authenticate(actor);
            assertThat(read(path).at("/items/1/roleCode").asText()).isEqualTo("RD_LEAD");
            assertThat(read(detail).at("/beforeValue/description").asText()).isEqualTo("原组任务");
            assertThat(read(path).at("/items/0/beforeValue/description").asText()).isEqualTo("原组任务");
        }
        authenticate(LEAD);
        db.update("DELETE FROM t_role_permission WHERE role_id=9651012 AND module_code='PERFORMANCE_ADJUSTMENT'");
        reject(path+"&changeId=9651097",404);
    }

    @Test void unassignedSheetRetainsEventsWithoutCurrentPointsUntilReassignment() throws Exception {
        authenticate(ADMIN);
        event("mgmt","MANAGEMENT","VIOLATION");
        event("standard","STANDARD","VIOLATION");
        db.update("UPDATE t_review_event SET sheet_id=9651003 WHERE sheet_id=9651002");
        String list=BASE+"?userId=9651003";
        String detail=BASE+"/detail?userId=9651003&revision=3&indicator=MANAGEMENT&eventKey=mgmt";
        assertThat(read(list).path("emptyReason").asText()).isEqualTo("MISSING_ROLE");
        assertThat(read(list).at("/page/total").asInt(-1)).isZero();
        reject(detail,404);
        for(int role:new int[]{-101,-102}) {
            db.update("UPDATE t_review_sheet SET role_id=? WHERE id=9651003",role);
            db.update("UPDATE t_review_member SET role_id=? WHERE user_id=9651003",role);
            assertThat(read(list).at("/page/total").asInt()).isEqualTo(2);
            var row=read(detail);
            assertThat(row.path("scoringMode").asText()).isEqualTo(role==-101?"RECORD_ONLY":"SCORED");
            assertThat(row.hasNonNull("signedPoints")).isEqualTo(role==-102);
        }
    }

    @ParameterizedTest
    @CsvSource({"-102,-101,SELF","-102,-101,DEPT_ONLY","-104,-103,SELF","-104,-103,DEPT_ONLY"})
    void teamSizeRequiresFullPerformanceScopeEvenWithAllSourcePermissions(int lead,int memberRole,String scope) throws Exception {
        for (String module : java.util.List.of("ISSUE","PRESALES_SUPPORT","RD_TASK")) grant(module,"ALL");
        db.update("UPDATE t_role_data_scope SET scope_code=? WHERE role_id=9651012 AND module_code='PERFORMANCE'",scope);
        db.update("UPDATE t_review_sheet SET role_id=? WHERE user_id=?",lead,LEAD.id());
        db.update("UPDATE t_review_member SET role_id=? WHERE user_id=?",lead,LEAD.id());
        String path="/api/performance/reviews/2025-05/users/"+LEAD.id()+"?revision=3";
        authenticate(LEAD);
        var initial=read(path);
        assertThat(initial.path("visibility").asText()).isEqualTo("FULL");
        assertThat(initial.has("memberCount")).isFalse();
        member(9651069,"outside-team",memberRole,9651010);
        assertThat(read(path)).isEqualTo(initial);
        authenticate(ADMIN);
        assertThat(read(path).path("memberCount").asInt()).isEqualTo(3);
        // Ordinary sheet reads use PERFORMANCE, independently of adjustment write scope.
        db.update("UPDATE t_role_data_scope SET scope_code='ALL' WHERE role_id=9651012 AND module_code='PERFORMANCE'");
        authenticate(LEAD);
        assertThat(read(path).path("memberCount").asInt()).isEqualTo(3);
        assertThat(read("/api/performance/reviews/2025-05/users/9651069?revision=3").path("memberCount").asInt()).isOne();
    }

    @Test void contextAndEmptyMonthsDoNotWriteAnything() throws Exception {
        int periods=db.queryForObject("SELECT COUNT(*) FROM t_review_period",Integer.class);
        int inputs=db.queryForObject("SELECT COUNT(*) FROM t_review_input",Integer.class);
        int runs=db.queryForObject("SELECT COUNT(*) FROM t_presales_oa_sync_run",Integer.class);
        var context=read(CONTEXT);
        assertThat(context.path("currentMonth").asText()).isEqualTo(YearMonth.from(clock.businessDate()).toString());
        assertThat(context.path("activationMonth").asText()).isEqualTo("2025-04");
        assertThat(context.path("legacyLastMonth").asText()).isEqualTo("2025-03");
        assertThat(context.path("canViewMonthly").asBoolean()).isTrue();
        reject(BASE.replace("2025-05","2025-03"),409);
        assertThat(read(BASE.replace("2025-05","2025-04")).path("availability").asText()).isEqualTo("NOT_CALCULATED");
        assertThat(read(BASE.replace("2025-05","2099-04")).path("availability").asText()).isEqualTo("NOT_STARTED");
        db.update("UPDATE t_review_cutover SET state='PREPARING'");
        assertThat(read(CONTEXT).path("activationMonth").isNull()).isTrue();
        reject(BASE,409);
        db.update("UPDATE t_review_cutover SET state='DISABLED'");
        assertThat(read(CONTEXT).path("canViewMonthly").asBoolean()).isFalse();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_period",Integer.class)).isEqualTo(periods);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_input",Integer.class)).isEqualTo(inputs);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_presales_oa_sync_run",Integer.class)).isEqualTo(runs);
    }

    @Test void targetActionsUseCurrentLeadAndSelectedSheetRole() throws Exception {
        authenticate(LEAD);
        String people=BASE+"/people?userId="+MEMBER;
        assertThat(read(people).at("/items/0/actions/STANDARD").toString()).isEqualTo("[\"ADD\",\"EDIT\",\"REMOVE\"]");
        assertThat(read(people).at("/items/0/actions/MANAGEMENT").size()).isEqualTo(3);
        assertThat(read(people).at("/items/0/actions/RD").size()).isEqualTo(2);
        assertThat(read(people).at("/items/0/actions/SUPPORT").size()).isEqualTo(2);
        assertThat(read(BASE+"/people?userId=9651002").at("/items/0/actions").isEmpty()).isTrue();
        assertThat(read(BASE+"?userId=9651003").path("emptyReason").asText()).isEqualTo("MISSING_ROLE");
        assertThat(read(BASE+"?q=missing").path("emptyReason").asText()).isEqualTo("NO_MATCH");
        db.update("UPDATE t_review_assignment SET role_id=-101 WHERE user_id=9651002");
        assertThat(read(people).at("/items/0/actions").isEmpty()).isTrue();
        authenticate(ADMIN);
        assertThat(read(BASE+"/people?userId=9651002").at("/items/0/actions/MANAGEMENT").size()).isEqualTo(3);
        db.update("UPDATE t_review_sheet SET self_confirmation='本人签字' WHERE id=?",MEMBER);
        assertThat(read(people).at("/items/0/actions").isEmpty()).isTrue();
    }

    @Test void currentAndFutureRolesAndLegacyGlobalActionsCannotBroadenTargets() throws Exception {
        authenticate(LEAD);
        String person=BASE+"/people?userId="+MEMBER;
        String sheet="/api/performance/reviews/2025-05/users/"+MEMBER+"?revision=3";
        String staff=BASE+"?userId="+MEMBER;
        assertThat(read(staff).path("allowedCreates").size()).isEqualTo(5);
        assertThat(read(sheet).at("/adjustmentActions/TRAINING").size()).isEqualTo(3);
        reject(BASE+"?revision=1&userId=9651004",404);
        db.update("""
            INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
            VALUES(9651002,'2099-01-01',-104,2,9651001,NOW())
            """);
        assertThat(read(person).at("/items/0/actions/STANDARD").size()).isEqualTo(3);
        db.update("UPDATE t_role_data_scope SET scope_code='ALL' WHERE role_id=9651012");
        assertThat(read(BASE+"/people?userId=9651004").at("/items/0/actions").isEmpty()).isTrue();
        db.update("UPDATE t_review_assignment SET role_id=-104 WHERE effective_month='2025-05-01'");
        assertThat(read(staff).path("allowedCreates").isEmpty()).isTrue();
        assertThat(read(BASE+"/people?userId=9651004").at("/items/0/actions/STANDARD").size()).isEqualTo(3);
        db.update("DELETE FROM t_role_permission WHERE role_id=9651012 AND module_code='PERFORMANCE_ADJUSTMENT'");
        assertThat(read(sheet).path("adjustmentActions").isEmpty()).isTrue();
        reject(person,404);
    }

    @Test void visibleCountsAndDetailsNeverDiscloseRestrictedInputs() throws Exception {
        authenticate(LEAD);
        String list=BASE+"?indicator=SUPPORT";
        String detail=BASE+"/detail?revision=3&userId=9651002&indicator=SUPPORT";
        var empty=read(list);
        assertThat(empty.path("emptyReason").asText()).isEqualTo("NO_VISIBLE_DEDUCTIONS");
        task(9651050,"SER01","001","INCLUDED",2);
        assertThat(read(list)).isEqualTo(empty);
        reject(detail+"&inputId=9651050",404);
        reject(BASE+"/people?userId=9651004",404);
        reject(BASE+"?userId=9651004",404);
        reject(BASE+"?revision=2",409);
        reject(detail+"&sourceKey=001",422);
        reject(detail+"&inputId=9651050&sourceKey=001&sourceType=SER01",422);
        db.update("DELETE FROM t_role_permission WHERE role_id=9651012 AND module_code='PERFORMANCE_ADJUSTMENT'");
        assertThat(read(CONTEXT).path("canViewLegacy").asBoolean()).isFalse();
        reject(detail+"&inputId=9651050",404);
        db.update("UPDATE t_review_assignment SET role_id=-101 WHERE user_id=9651002");
        reject(CONTEXT,403);
        reject(list,403);
        reject(detail+"&inputId=9651050",403);
        authenticate(ADMIN);
        var row=read(detail+"&sourceKey=001&sourceType=SER01");
        assertThat(row.path("sourceKey").asText()).isEqualTo("001");
        assertThat(row.path("actions").toString()).isEqualTo("[\"SET\"]");
        assertThat(row.path("originalDeduction").decimalValue()).isEqualByComparingTo("1");
        reject(detail.replace("revision=3","revision=1")+"&inputId=9651050",409);
    }
}
