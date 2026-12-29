package com.prdmanage.module.performance;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
class ReviewAdjustmentScopeContractTest extends AdjustmentPublicationFixture {
    @Test void pendingTransferRemovesOldDutyEvenAfterTheMonthEndsWithoutGivingNewLeadOldEvidence() throws Exception {
        dutyOnly(-102);
        String status="/api/performance/reviews/2025-05/refresh-status";
        var before=read(status);
        String person=BASE+"/people?userId="+MEMBER;
        assertThat(read(person).required("total").asInt()).isOne();
        pendingTransfer();
        var pending=read(status);
        assertThat(pending.required("accessStamp")).isNotEqualTo(before.required("accessStamp"));
        assertThat(pending.required("revision")).isEqualTo(before.required("revision"));
        reject(person,404);
        reject(BASE+"/editor-context?userId="+MEMBER+"&indicator=STANDARD&revision=4",404);
        reject(BASE+"/history?userId="+MEMBER+"&indicator=SUPPORT&revision=4",404);
        assertThat(read(BASE+"/people").required("total").asInt(-1)).isZero();
        dutyOnly(-104);
        reject(person,404);
        authenticate(ADMIN);
        var authorized=read(person);
        assertThat(authorized.required("total").asInt()).isOne();
        assertThat(authorized.at("/items/0/actions").size()).isZero();
        String evidence="/api/performance/reviews/2025-05/users/"+MEMBER+"/lines/SUPPORT?revision=4";
        assertThat(read(evidence).required("roleRefreshPending").asBoolean()).isTrue();
        reject(evidence+"&periodVersion=99999",409);
    }

    private void dutyOnly(int role) {
        db.update("UPDATE t_review_assignment SET role_id=? WHERE user_id=?",role,LEAD.id());
        db.update("DELETE FROM t_role_permission WHERE role_id=9651012 AND module_code='PERFORMANCE_ADJUSTMENT'");
        db.update("UPDATE t_role_data_scope SET scope_code='SELF' WHERE role_id=9651012");
        authenticate(LEAD);
    }

    @ParameterizedTest
    @CsvSource({"-102,9007199254741602,9651004","-104,9651004,9007199254741602"})
    void minimalScopeCanAdjustButCannotReadWholeSheet(int role,String target,String other) throws Exception {
        dutyOnly(role);
        var context=read(CONTEXT);
        assertThat(context.path("canViewMonthly").asBoolean()).isTrue();
        assertThat(context.required("canViewLegacy").asBoolean()).isFalse();
        var people=read(BASE+"/people");
        assertThat(people.path("total").asInt()).isOne();
        assertThat(people.at("/items/0/userId").asText()).isEqualTo(target);
        assertThat(people.at("/items/0/actions").size()).isEqualTo(7);
        reject(BASE+"/people?userId="+other,404);
        reject(BASE+"/people?userId="+LEAD.id(),404);
        reject("/api/performance/reviews/2025-05/users/"+target+"?revision=4",404);
        reject("/api/performance-adjustments",403);
        reject("/api/performance-adjustments/people?assessmentMonth=202503",403);
        String params="?indicator=SUPPORT&userId="+target+"&revision=4";
        var row=read(BASE+params).at("/page/items/0");
        assertThat(row.path("sourceKey").asText()).isEqualTo("adj-shared");
        assertThat(row.hasNonNull("title")).isFalse();
        var entry=read(BASE+"/detail"+params+"&inputId="+row.required("inputId").asText());
        assertThat(entry.hasNonNull("plannedOn")).isTrue();
        for (String field:new String[]{"nodeName","completionField","scopeReason","total","score"})
            assertThat(entry.hasNonNull(field)).as(field).isFalse();
        var set=command("SET").put("userId",target).put("fixedDeduction",0);
        var receipt=send(set,200);
        assertThat(receipt.has("pendingCount")).isFalse();
        assertThat(send(set,200)).isEqualTo(receipt);
        var changed=read(BASE+"/history?indicator=SUPPORT&userId="+target+"&revision=5").at("/items/0");
        assertThat(changed.hasNonNull("scoreDelta")).isTrue();
        assertThat(changed.at("/beforeValue/score").isNumber()).isFalse();
        assertThat(changed.at("/afterValue/total").isNumber()).isFalse();
        send(command("RESTORE").put("userId",target),200);
    }

    @Test void authorityIsRecheckedWithoutChangingTheRevision() throws Exception {
        dutyOnly(-102);
        var status="/api/performance/reviews/2025-05/refresh-status";
        var stamp=read(status).required("accessStamp");
        String path=BASE+"/editor-context?indicator=MANAGEMENT&userId="+MEMBER+"&revision=4";
        var input=read(path);
        assertThat(input.path("scoringMode").asText()).isEqualTo("RECORD_ONLY");
        assertThat(input.has("lines") || input.has("events")).isFalse();
        db.update("UPDATE t_review_assignment SET role_id=-101 WHERE user_id=?",LEAD.id());
        assertThat(read(status).required("accessStamp")).isNotEqualTo(stamp);
        reject(path,403);
        reject(CONTEXT,403);
        send(command("SET").put("fixedDeduction",0),403);
    }

    @Test void reviewOnlyReaderLosesEvidenceWithoutChangingTheRevision() throws Exception {
        addProjectTask();
        db.update("DELETE FROM t_review_assignment WHERE user_id=?",LEAD.id());
        db.update("DELETE FROM t_role_permission WHERE role_id=9651012 AND module_code='PERFORMANCE_ADJUSTMENT'");
        authenticate(LEAD);
        reject(CONTEXT,403);
        String status="/api/performance/reviews/2025-05/refresh-status";
        String evidence="/api/performance/reviews/2025-05/users/"+MEMBER+"/lines/RD?revision=5";
        var before=read(status);
        assertThat(read(evidence).at("/page/items/0/label").isTextual()).isTrue();
        db.update("DELETE FROM t_rd_project_member WHERE project_id=9651200 AND user_id=9651002");
        var after=read(status);
        assertThat(after.required("revision")).isEqualTo(before.required("revision"));
        assertThat(after.required("accessStamp")).isNotEqualTo(before.required("accessStamp"));
        assertThat(read(evidence).at("/page/total").asInt(-1)).isZero();
    }

    @Test void newTaskDoesNotRevokeExistingAccessButSimultaneousRemovalDoes() throws Exception {
        grant("RD_TASK","PARTICIPATED");
        authenticate(LEAD);
        String status="/api/performance/reviews/2025-05/refresh-status";
        insertTask();
        var original=read(status).required("accessStamp");
        db.update("""
            INSERT INTO t_rd_project(id,project_no,name,manager_id,project_type,development_type,project_size,status,create_time,update_time)
            VALUES (9651203,'ADJ-PRJ-2','新增项目',9651001,'SOFTWARE','ITERATION','SMALL','IN_PROGRESS','2025-04-01',NOW())
            """);
        db.update("INSERT INTO t_rd_project_member(project_id,user_id,create_time,update_time) VALUES(9651203,9651002,NOW(),NOW())");
        db.update("""
            INSERT INTO t_rd_task(id,project_id,task_no,name,status,planned_end_date,actual_end_date,create_time,update_time)
            VALUES (9651202,9651203,'ADJ-RD-2','另一任务','COMPLETED','2025-04-30','2025-05-02','2025-04-01',NOW())
            """);
        db.update("INSERT INTO t_rd_task_participant(task_id,role,user_id,create_time) VALUES (9651202,'OWNER',9651004,NOW())");
        refresh(5);
        var next=read(status+"?previousRevision=5");
        assertThat(next.required("previousAccessStamp")).isEqualTo(original);
        assertThat(next.required("accessStamp")).isNotEqualTo(original);
        for (String path:java.util.List.of(BASE,"/api/performance/reviews?month=2025-05")) {
            var shown=read(path);
            assertThat(shown.required("revision")).isEqualTo(next.required("revision"));
            assertThat(shown.required("accessStamp")).isEqualTo(next.required("accessStamp"));
        }
        db.update("DELETE FROM t_rd_project_member WHERE project_id=9651203 AND user_id=9651002");
        var narrowed=read(status+"?previousRevision=5");
        assertThat(narrowed.required("previousAccessStamp")).isEqualTo(original);
        assertThat(narrowed.required("accessStamp")).isNotEqualTo(next.required("accessStamp"));
        db.update("DELETE FROM t_rd_project_member WHERE project_id=9651200 AND user_id=9651002");
        refresh(6);
        var revoked=read(status+"?previousRevision=6");
        assertThat(revoked.required("previousAccessStamp")).isNotEqualTo(next.required("accessStamp"));
        // Supply just the opaque test values to the isolated browser replay, never a session or staff data.
        var fixture=java.nio.file.Path.of("target","review-access-fixture.json");
        java.nio.file.Files.createDirectories(fixture.getParent());
        json.writeValue(fixture.toFile(),java.util.Map.of(
                "newOnlyRemoved",narrowed.required("accessStamp"), "initial",original, "added",next.required("accessStamp"),
                "addedPrior",next.required("previousAccessStamp"), "removed",revoked.required("accessStamp"),
                "removedPrior",revoked.required("previousAccessStamp"),
                "removedInitial",read(status+"?previousRevision=5").required("previousAccessStamp")));
    }

    private void addProjectTask() {
        grant("RD_TASK","PARTICIPATED");
        insertTask();
    }

    private void insertTask() {
        db.update("""
            INSERT INTO t_rd_project(id,project_no,name,manager_id,project_type,development_type,project_size,status,create_time,update_time)
            VALUES (9651200,'ADJ-PRJ','共享研发',9651001,'SOFTWARE','ITERATION','SMALL','IN_PROGRESS','2025-04-01',NOW())
            """);
        db.update("INSERT INTO t_rd_project_member(project_id,user_id,create_time,update_time) VALUES(9651200,9651002,NOW(),NOW())");
        db.update("""
            INSERT INTO t_rd_task(id,project_id,task_no,name,status,planned_end_date,actual_end_date,create_time,update_time)
            VALUES (9651201,9651200,'ADJ-RD','跨月研发','COMPLETED','2025-04-30','2025-05-02','2025-04-01',NOW())
            """);
        db.update("INSERT INTO t_rd_task_participant(task_id,role,user_id,create_time) VALUES (9651201,'OWNER',9007199254741602,NOW())");
        refresh(4);
    }

    @Test void losingProjectMembershipRevokesSourceFieldsWithoutChangingScores() throws Exception {
        addProjectTask();
        authenticate(LEAD);
        String status="/api/performance/reviews/2025-05/refresh-status";
        String path=BASE+"?indicator=RD&userId="+MEMBER+"&revision=5";
        var before=read(status);
        assertThat(read(path).at("/page/items/0/title").isTextual()).isTrue();
        db.update("DELETE FROM t_rd_project_member WHERE project_id=9651200 AND user_id=9651002");
        var after=read(status);
        assertThat(after.required("revision")).isEqualTo(before.required("revision"));
        assertThat(after.required("accessStamp")).isNotEqualTo(before.required("accessStamp"));
        var row=read(path).at("/page/items/0");
        assertThat(row.hasNonNull("title")).isFalse();
        assertThat(row.hasNonNull("sourceKey")).isTrue();
    }

    @Test void archiveScopeUsesCurrentAndHistoricalGrantsWithoutMonthlyRights() throws Exception {
        db.update("INSERT INTO t_review_snapshot_user SELECT 'test',id,user_no,display_name,department_id,status,employment_status FROM t_user WHERE id IN (9651002,9007199254741602)");
        db.update("""
            INSERT INTO t_performance_adjustment(id,user_id,assessment_month,module_type,adjustment_score,description,
                adjusted_by,adjusted_on,create_time,update_time)
            VALUES (9651701,9007199254741602,'202503','OTHER',1,'archive',9651002,'2025-03-10',NOW(),NOW())
            """);
        db.update("""
            INSERT INTO t_review_snapshot_performance_adjustment
            SELECT 'test',id,user_id,assessment_month,module_type,business_id,business_key,adjustment_score,description,
                adjusted_by,adjusted_on FROM t_performance_adjustment WHERE id=9651701
            """);
        db.update("""
            INSERT INTO t_review_legacy_fact(archive_batch,month,dimension,user_id,source_key,facts,ownership,
                scope_basis,adjustments,attachment_refs,display_fields)
            VALUES ('test','2025-03-01','ACCESS',9651002,'PERFORMANCE_ADJUSTMENT:9007199254741602','{}','{}','{}','{}','{}','{}')
            """);
        db.update("DELETE FROM t_review_assignment WHERE user_id=?",LEAD.id());
        db.update("DELETE FROM t_role_permission WHERE role_id=9651012 AND module_code='PERFORMANCE'");
        authenticate(LEAD);
        String path=CONTEXT+"?legacyMonth=202503";
        String people="/api/performance-adjustments/people?assessmentMonth=202503";
        db.update("UPDATE t_review_snapshot_user SET display_name='archived-name',user_no='archived-no' WHERE id=9007199254741602");
        assertThat(read(people+"&q=archived-name").at("/items/0/userId").asText()).isEqualTo("9007199254741602");
        assertThat(read(people+"&q=archived-no").required("total").asInt()).isOne();
        assertThat(read(people+"&userId=9007199254741602").at("/items/0/displayName").asText()).isEqualTo("archived-name");
        assertThat(read(people+"&userId=9651002").required("total").asInt()).isZero();
        assertThat(read(people+"&pageNum=2").required("items").size()).isZero();
        assertThat(read(people+"&pageNum=2").required("total").asInt()).isOne();
        assertThat(read(people.replace("202503","202502")).required("total").asInt()).isZero();
        reject(people.replace("202503","202505"),409);
        var before=read(path);
        assertThat(before.path("canViewMonthly").asBoolean()).isFalse();
        var stamp=before.required("legacyAccessStamp");
        assertThat(stamp.asText()).hasSize(64);
        assertThat(read("/api/performance-adjustments?assessmentMonth=202503").path("total").asInt()).isOne();
        db.update("UPDATE t_role_data_scope SET scope_code='SELF' WHERE role_id=9651012");
        assertThat(read(path).required("legacyAccessStamp")).isNotEqualTo(stamp);
        assertThat(read(people+"&userId=9007199254741602").required("total").asInt()).isZero();
        assertThat(read(people).required("items").size()).isZero();
        assertThat(read("/api/performance-adjustments?assessmentMonth=202503").path("total").asInt(-1)).isZero();
        db.update("DELETE FROM t_role_permission WHERE role_id=9651012");
        reject(path,403);
        reject(people,403);
    }

    @Test void hiddenSourceLabelsCannotBeSearched() throws Exception {
        dutyOnly(-102);
        db.update("UPDATE t_review_input SET label='独立原单标题' WHERE revision=4 AND source_key='adj-shared'");
        assertThat(read(BASE+"?q=独立原单标题").at("/page/total").asInt()).isZero();
        assertThat(read(BASE+"?q=adj-shared").at("/page/total").asInt()).isOne();
    }
}
