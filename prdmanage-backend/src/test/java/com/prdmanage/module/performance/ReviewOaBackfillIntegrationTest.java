package com.prdmanage.module.performance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.performance.review.ReviewOaBackfillController;
import com.prdmanage.module.performance.review.ReviewOaBackfillService.Request;
import com.prdmanage.module.performance.review.ReviewOaFactMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties="prdmanage.review.grants=984201:CALCULATE")
@Transactional
@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT", matches="true")
class ReviewOaBackfillIntegrationTest {
    static final CurrentUser ADMIN = new CurrentUser(984201,"bf-admin","演练",true);
    static final Request REQUEST = new Request("bf-1","SER01","984203");
    @Autowired JdbcTemplate db;
    @Autowired BusinessClock clock;
    @Autowired ReviewOaBackfillController controller;
    @Autowired ReviewOaFactMapper facts;

    @DynamicPropertySource
    static void isolation(DynamicPropertyRegistry registry) {
        PerformanceIntegrationTest.isolation(registry);
    }

    @BeforeEach
    void seed() {
        assertThat(db.queryForObject("SELECT DATABASE()",String.class)).isEqualTo("prdmanage_performance_it");
        db.update("""
            INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time)
            SELECT 984201,'bf-admin','演练',id,'ACTIVE',TRUE,'locked',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)
            FROM t_department WHERE dept_no='ROOT'
            """);
        db.update("""
            INSERT INTO t_presales_support(id,support_no,title,status,proposed_by,proposed_on,requirement_html,create_time,update_time)
            VALUES(984202,'bf-oa','本地标题','IN_PROGRESS',984201,?,'测试',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
            """,clock.businessDate());
        db.update("""
            INSERT INTO t_presales_oa_sync_run(id,started_by,config_snapshot,status,stage,started_at,finished_at,total_count,raw_row_count)
            VALUES(984203,984201,'{}','SUCCEEDED','DONE',?,?,1,1)
            """,clock.utcDateTime().minusSeconds(2),clock.utcDateTime());
        db.update("""
            INSERT INTO t_presales_oa_source(support_id,danh,raw_rows,synced_at,content_hash,applied_values,mapping_values)
            SELECT 984202,'bf-oa',JSON_ARRAY(JSON_OBJECT('DANH','bf-oa','NODENAME','05D 工程师处理（图书）',
                'SHENQRQ',?,'KEFXQMS','<p>原始标题</p>')),finished_at,REPEAT('a',64),'{}',
                JSON_OBJECT('ownerIds',JSON_ARRAY('984201'),'expectedState','MISSING')
                FROM t_presales_oa_sync_run WHERE id=984203
            """,clock.businessDate().toString());
    }

    @Test void retriesAreIdempotentAndNeverCertifyTheInput() {
        var first = controller.backfill(ADMIN,REQUEST).data();
        assertThat(first.path("inserted").asInt()).isEqualTo(1);
        assertThat(controller.backfill(ADMIN,REQUEST).data()).isEqualTo(first);
        var repeat = controller.backfill(ADMIN,new Request("bf-2","SER01","984203")).data();
        assertThat(repeat.path("inserted").asInt()).isZero();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_observation WHERE danh='bf-oa'",Integer.class)).isOne();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_oa_fact WHERE danh='bf-oa'",Integer.class)).isOne();
        assertThat(db.queryForObject("SELECT state FROM t_review_coverage WHERE workflow_type='SER01' AND run_id=984203",
            String.class)).isEqualTo("UNKNOWN");
        db.update("UPDATE t_presales_support SET title='后续修改' WHERE id=984202");
        var task=facts.load(clock.businessDate()).stream().filter(t->t.sourceKey().equals("bf-oa")).findFirst().orElseThrow();
        assertThat(task.state()).isEqualTo("INCLUDED");
        assertThat(task.label()).isEqualTo("原始标题");
        assertThat(task.owners()).containsExactly(984201L);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "VALUE,2026-12-15,2026-12-15",
        "CARRIED,,2026-12-15",
        "INVALID,2026-02-30,2026-12-15",
        "INVALID,2026-02-30,",
        "MISSING,,",
        "CLEARED,'',"
    })
    void restoreOnlyVerifiedDateBasis(String state,String raw,String effective) {
        if (raw!=null) db.update("""
            UPDATE t_presales_oa_source SET raw_rows=JSON_SET(raw_rows,'$[0].YUJWCRQ',?)
            WHERE support_id=984202
            """,raw);
        db.update("""
            UPDATE t_presales_oa_source SET mapping_values=JSON_SET(mapping_values,'$.expectedState',?,'$.expectedDate',?)
            WHERE support_id=984202
            """,state,effective);
        assertThat(controller.backfill(ADMIN,REQUEST).data().path("inserted").asInt()).isOne();
        assertThat(db.queryForObject("SELECT expected_state FROM t_review_oa_fact WHERE danh='bf-oa'",String.class))
                .isEqualTo(state);
        assertThat(db.queryForObject("SELECT CAST(plan_on AS CHAR) FROM t_review_oa_fact WHERE danh='bf-oa'",String.class))
                .isEqualTo(effective);
        assertThat(db.queryForObject("SELECT expected_completion_date FROM t_presales_support WHERE id=984202",String.class))
                .isNull();
        // A historical calculation must reconstruct the old plan from applied_on without rewriting this new fact.
        var old=facts.load(clock.businessDate()).stream().filter(task->task.sourceKey().equals("bf-oa")).findFirst().orElseThrow();
        assertThat(old.plannedOn()).isEqualTo(clock.businessDate().plusDays(7));
    }

    @Test void certifiedGapCannotBeBackfilled() {
        db.update("INSERT INTO t_review_coverage VALUES('SER01',984203,?,'COMPLETE','fixture',NULL,UTC_TIMESTAMP(3))",
                clock.businessDate());
        assertThatThrownBy(()->controller.backfill(ADMIN,REQUEST)).isInstanceOf(ApiException.class);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_observation WHERE danh='bf-oa'",Integer.class)).isZero();
    }

    @Test void observationsAreImmutableAndOnlyReuseMatchingDatesAndStates() {
        controller.backfill(ADMIN,REQUEST);
        var rows=com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
        var row=rows.addObject().put("NODENAME","05D工程师处理").put("SHENQRQ","2026-12-08")
            .put("YUJWCRQ","2026-12-15");
        for(long run:new long[]{984205,984205,984204,984206})
            facts.observeSnapshot("SER01","bf-oa",984202L,run,rows,java.util.List.of(984201L));
        row.put("YUJWCRQ","2026-12-16");
        facts.observeSnapshot("SER01","bf-oa",984202L,984207L,rows,java.util.List.of(984201L));
        row.putNull("YUJWCRQ");
        facts.observeSnapshot("SER01","bf-oa",984202L,984208L,rows,java.util.List.of(984201L));
        assertThat(db.queryForList("""
            SELECT expected_state FROM t_review_oa_fact WHERE danh='bf-oa' ORDER BY run_id
            """,String.class)).containsExactly("MISSING","VALUE","VALUE","CLEARED");
        assertThat(db.queryForList("""
            SELECT run_id FROM t_review_observation WHERE danh='bf-oa' ORDER BY run_id
            """,Long.class)).containsExactly(984203L,984205L,984206L,984207L,984208L);
    }

    @Test void legacyNodeCanBeReadWithoutMutatingItsSnapshot() {
        controller.backfill(ADMIN,REQUEST);
        db.update("UPDATE t_review_oa_fact SET quality='UNASSIGNED',source_title=NULL WHERE danh='bf-oa'");
        var task=facts.load(clock.businessDate()).stream().filter(t->t.sourceKey().equals("bf-oa")).findFirst().orElseThrow();
        assertThat(task.state()).isEqualTo("INCLUDED");
        assertThat(task.label()).isNotEqualTo(task.sourceKey());
        assertThat(controller.backfill(ADMIN,new Request("bf-rescan","SER01","984203")).data()
                .path("resyncRequired").asBoolean()).isTrue();
        assertThat(db.queryForObject("SELECT quality FROM t_review_oa_fact WHERE danh='bf-oa'",String.class))
                .isEqualTo("UNASSIGNED");
    }

    @Test void legacyClosedNodeNeedsFreshSubmissionInsteadOfInventingOne() {
        controller.backfill(ADMIN,REQUEST);
        db.update("UPDATE t_review_oa_fact SET quality='UNASSIGNED',node_name='06 任务关闭' WHERE danh='bf-oa'");
        var task=facts.load(clock.businessDate()).stream().filter(t->t.sourceKey().equals("bf-oa")).findFirst().orElseThrow();
        assertThat(task.state()).isEqualTo("PENDING");
        assertThat(task.completedOn()).isNull();
        assertThat(task.reason()).contains("缺完成日期");
    }

    @Test void laterRunCannotSupplyAnEarlierBatch() {
        db.update("""
            INSERT INTO t_presales_oa_sync_run(id,started_by,config_snapshot,status,stage,started_at,finished_at)
            VALUES(984204,984201,'{}','SUCCEEDED','DONE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
            """);
        assertThatThrownBy(()->controller.backfill(ADMIN,REQUEST)).isInstanceOf(ApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings={"raw_rows='[]'","raw_rows='[{}]'","raw_rows='[{\"DANH\":\"wrong\"}]'",
            "mapping_values=NULL", "mapping_values='{\"ownerIds\":[\"984201\"],\"ownersConfirmed\":true}'",
            "mapping_values=JSON_REMOVE(mapping_values,'$.expectedState')",
            "mapping_values=JSON_SET(mapping_values,'$.expectedState','VALUE','$.expectedDate','2026-12-15')",
            "mapping_values=JSON_SET(mapping_values,'$.expectedState','CARRIED')",
            "mapping_values=JSON_SET(mapping_values,'$.expectedState','INVALID','$.expectedDate','not-a-date')",
            "synced_at=DATE_SUB(synced_at,INTERVAL 1 DAY)"})
    void incompleteProofRequiresNewSync(String replacement) {
        db.update("UPDATE t_presales_oa_source SET "+replacement+" WHERE support_id=984202");
        assertThatThrownBy(()->controller.backfill(ADMIN,REQUEST)).isInstanceOf(ApiException.class);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_observation WHERE danh='bf-oa'",Integer.class)).isZero();
    }

    @Test void failedRunCannotBeReplayed() {
        db.update("UPDATE t_presales_oa_sync_run SET status='PARTIAL_FAILED' WHERE id=984203");
        assertThatThrownBy(()->controller.backfill(ADMIN,REQUEST)).isInstanceOf(ApiException.class);
    }

    @Test void acceptsNumericIdsFromEarlierVersions() {
        db.update("UPDATE t_presales_oa_source SET mapping_values=JSON_SET(mapping_values,'$.ownerIds',JSON_ARRAY(984201)) WHERE support_id=984202");
        assertThat(controller.backfill(ADMIN,REQUEST).data().path("inserted").asInt()).isOne();
    }

    @Test void administratorNeedsExplicitCalculateGrant() {
        assertThatThrownBy(()->controller.backfill(new CurrentUser(984204,"other","其他",true),REQUEST))
                .isInstanceOf(ApiException.class);
    }

    @Test void checkPrivilegesBeforeReplayingReceipt() {
        controller.backfill(ADMIN,REQUEST);
        assertThatThrownBy(()->controller.backfill(new CurrentUser(984201,"bf-admin","演练",false),REQUEST))
                .isInstanceOf(ApiException.class);
    }
}
