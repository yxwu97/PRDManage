package com.prdmanage.module.performance;

import static org.assertj.core.api.Assertions.*;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.file.FileBindingService;
import com.prdmanage.module.performance.review.ReviewArchiveService;
import com.prdmanage.module.performance.review.ReviewPeriodMapper;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@DirtiesContext
@Import(PerformanceIntegrationTest.FixedClock.class)
@Transactional
@EnabledIfEnvironmentVariable(named = "PRD_PERFORMANCE_IT", matches = "true")
class ReviewCutoverIntegrationTest {
    private static final CurrentUser ADMIN = new CurrentUser(927001, "archive-adm", "切换管理员", true);
    private static final CurrentUser USER = new CurrentUser(927002, "archive-user", "归档工程师", false);
    private static final LocalDate M = LocalDate.of(2026, 11, 1);
    private static final String BATCH = "cutover-it";
    private static final ObjectKey ADJUSTMENT = new ObjectKey(TargetType.PERFORMANCE_ADJUSTMENT, 927006);

    @Autowired JdbcTemplate db;
    @Autowired ReviewArchiveService archive;
    @Autowired ReviewPeriodMapper periods;
    @Autowired com.prdmanage.module.performance.review.ReviewRoleService roles;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper json;
    @Autowired PerformanceService service;
    @Autowired PerformanceAnalysisService analysis;
    @Autowired ObjectAccessService access;
    @Autowired FileBindingService files;

    @DynamicPropertySource
    static void isolation(DynamicPropertyRegistry registry) {
        PerformanceIntegrationTest.isolation(registry);
    }

    @BeforeEach
    void seed() {
        assertThat(db.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("prdmanage_performance_it");
        assertThat(periods.cutover().activationMonth()).isNull();
        for (var actor : List.of(ADMIN, USER)) {
            db.update("""
                    INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,
                        password_hash,create_time,update_time)
                    SELECT ?,?,?,id,'ACTIVE',?,'locked',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)
                    FROM t_department WHERE dept_no='ROOT'
                    """, actor.id(), actor.userNo(), actor.displayName(), actor.systemAdmin());
        }
        db.update("""
                INSERT INTO t_user_role(user_id,role_id,create_time)
                SELECT ?,id,UTC_TIMESTAMP(3) FROM t_role WHERE role_code='RD_ENGINEER'
                """, USER.id());
        db.update("""
                INSERT INTO t_issue(id,issue_no,title,type,status,proposed_by,proposed_on,expected_completion_date,
                    actual_completion_date,problem_html,create_time,update_time)
                VALUES (927003,'HIS-ISSUE','归档工单','REQUIREMENT','RESOLVED',?,'2026-10-01','2026-10-05',
                    '2026-10-07','','2026-10-01',UTC_TIMESTAMP(3))
                """, USER.id());
        db.update("INSERT INTO t_issue_participant(issue_id,role,user_id,create_time) VALUES (927003,'OWNER',?,UTC_TIMESTAMP(3))",
                USER.id());
        db.update("""
                INSERT INTO t_rd_project(id,project_no,name,manager_id,project_type,development_type,project_size,status,
                    create_time,update_time)
                VALUES (927004,'HIS-PRJ','归档项目',?,'SOFTWARE','ITERATION','SMALL','IN_PROGRESS',
                    '2026-10-01',UTC_TIMESTAMP(3))
                """, USER.id());
        db.update("""
                INSERT INTO t_rd_task(id,project_id,task_no,name,status,planned_end_date,actual_end_date,create_time,update_time)
                VALUES (927005,927004,'HIS-TASK','归档任务','COMPLETED','2026-10-05','2026-10-09','2026-10-01',UTC_TIMESTAMP(3))
                """);
        db.update("""
                INSERT INTO t_rd_task_participant(task_id,role,user_id,create_time)
                VALUES (927005,'OWNER',?,UTC_TIMESTAMP(3))
                """, USER.id());
        db.update("""
                INSERT INTO t_performance_adjustment(id,user_id,assessment_month,module_type,business_id,adjustment_score,
                    description,adjusted_by,adjusted_on,create_time,update_time)
                VALUES (927006,?,'202610','ISSUE',927003,2.0,'历史调整',?,'2026-10-08',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, USER.id(), ADMIN.id());
    }

    private void prepare() {
        db.update("UPDATE t_review_cutover SET activation_month=? WHERE id=1", M);
        archive.prepare(M, BATCH);
    }

    @Test void preActivationDraftCannotBeSubmittedAfterModeOrConfigChanges() {
        var preset=roles.members(ADMIN,null,null,null,USER.id(),1,10).items().getFirst();
        assertThat(preset.effectiveMonth()).isNull();
        db.update("UPDATE t_review_cutover SET activation_month='2026-11-01' WHERE id=1");
        var raw = json.createObjectNode().put("requestId","old-preset");
        raw.putArray("changes").addObject().put("userId",Long.toString(USER.id())).put("roleCode","RD_MEMBER").put("version","0");
        raw.putObject("editContext").put("mode","PRESET").put("effectiveMonth","2026-11")
                .put("cutoverVersion",Long.toString(periods.cutover().version()));
        var input=json.convertValue(raw,com.prdmanage.module.performance.review.ReviewRoleService.Assignment.class);
        db.update("UPDATE t_review_cutover SET version=version+1 WHERE id=1");
        assertThatThrownBy(()->roles.assign(ADMIN,input)).isInstanceOfSatisfying(ApiException.class,
                e->assertThat(e.status().value()).isEqualTo(409));
        db.update("""
            UPDATE t_review_cutover SET version=version-1,state='ACTIVE',archive_batch='test',
                check_summary=JSON_OBJECT('ok',true) WHERE id=1
            """);
        assertThatThrownBy(()->roles.assign(ADMIN,input)).isInstanceOfSatisfying(ApiException.class,
                e->assertThat(e.status().value()).isEqualTo(409));
        db.update("UPDATE t_review_cutover SET activation_month='2026-12-01' WHERE id=1");
        var row=json.valueToTree(roles.members(ADMIN,null,null,null,USER.id(),1,10).items().getFirst());
        assertThat(row.path("mode").asText()).isEqualTo("PRESET");
        ((com.fasterxml.jackson.databind.node.ObjectNode)raw.get("editContext")).put("effectiveMonth","2026-12");
        raw.put("requestId","future");
        roles.assign(ADMIN,json.convertValue(raw,com.prdmanage.module.performance.review.ReviewRoleService.Assignment.class));
        assertThat(db.queryForObject("SELECT count(*) FROM t_review_role_change WHERE user_id=?",Integer.class,USER.id())).isOne();
        assertThat(db.queryForObject("SELECT count(*) FROM t_review_refresh WHERE role_seq>0",Integer.class)).isZero();
    }

    private void activate() {
        prepare();
        archive.stage(BATCH);
        archive.activate(BATCH);
        assertThat(periods.cutover().active()).isTrue();
    }

    @Test
    void rejectsUnconfiguredCutoverAndSourceDrift() {
        assertThatThrownBy(() -> archive.prepare(M, BATCH)).isInstanceOf(ApiException.class);
        prepare();
        archive.stage(BATCH);
        db.update("UPDATE t_issue SET title='补录' WHERE id=927003");
        assertThatThrownBy(() -> archive.activate(BATCH)).isInstanceOf(ApiException.class);
        assertThat(periods.cutover().state()).isEqualTo("PREPARING");
    }

    @Test
    void replaysBothDimensionsAfterRetryWithoutReadingMutableResults() {
        var query = new PerformanceTypes.AnalysisQuery("2026-10", PerformanceTypes.Dimension.TOTAL,
                List.of(USER.id()), USER.id(), true, true);
        var trend = analysis.analyze(ADMIN, query);
        var exported = service.export(ADMIN, "2026-10", USER.userNo(), true, true, 0, 20);
        var issue = service.scoreDetail(ADMIN, USER.id(), "2026-10");
        var task = service.taskScoreDetail(ADMIN, USER.id(), "2026-10");
        var own = service.list(USER, "2026-10", USER.userNo(), true, true, 1, 20);
        prepare();
        archive.stage(BATCH);
        archive.stage(BATCH);
        archive.activate(BATCH);
        db.update("UPDATE t_issue SET title='修改后',expected_completion_date='2026-10-10' WHERE id=927003");
        db.update("UPDATE t_rd_task SET name='修改后',planned_end_date='2026-10-12' WHERE id=927005");
        assertThat(service.list(USER, null, USER.userNo(), true, true, 1, 20)).isEqualTo(own);
        assertThat(service.export(ADMIN, null, USER.userNo(), true, true, 0, 20)).isEqualTo(exported);
        assertThat(service.scoreDetail(ADMIN, USER.id(), "2026-10")).isEqualTo(issue);
        assertThat(service.taskScoreDetail(ADMIN, USER.id(), "2026-10")).isEqualTo(task);
        var archived = service.archivedTasks(ADMIN, USER.id(), "2026-10", "OVERDUE_COMPLETED", 1, 10);
        assertThat(archived.total()).isOne();
        assertThat(archived.items().getFirst().taskId()).isEqualTo("927005");
        assertThat(archived.items().getFirst().overdueDays()).isEqualTo(4);
        assertThat(archived.items().getFirst().title()).isEqualTo("归档任务");
        assertThat(service.issues(ADMIN, USER.id(), "2026-10", "OVERDUE_COMPLETED", 1, 10).items())
                .extracting(PerformanceTypes.Issue::title).containsExactly("归档工单");
        assertThat(analysis.analyze(ADMIN, query)).isEqualTo(trend);
        assertThatThrownBy(() -> service.tasks(ADMIN, "202611", null, true, true, 1, 20))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(409));
        assertThatThrownBy(() -> service.export(ADMIN, "2026-11", null, true, true, 0, 20))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void neverExpandsHistoricalVisibilityAndHonorsCurrentRevocation() {
        db.update("""
                UPDATE t_role_data_scope SET scope_code='SELF' WHERE module_code='PERFORMANCE'
                AND role_id=(SELECT id FROM t_role WHERE role_code='RD_ENGINEER')
                """);
        db.update("""
                INSERT INTO t_user_role(user_id,role_id,create_time)
                SELECT ?,id,UTC_TIMESTAMP(3) FROM t_role WHERE role_code='RD_ENGINEER'
                """, ADMIN.id());
        activate();
        db.update("""
                UPDATE t_role_data_scope SET scope_code='ALL' WHERE module_code='PERFORMANCE'
                AND role_id=(SELECT id FROM t_role WHERE role_code='RD_ENGINEER')
                """);
        assertThat(service.list(USER,null,null,true,true,1,20).items())
                .extracting(row -> row.person().userId()).containsExactly(USER.id());
        assertThatThrownBy(() -> service.scoreDetail(USER,ADMIN.id(),null)).isInstanceOf(ApiException.class);
        db.update("DELETE FROM t_user_role WHERE user_id=?", USER.id());
        assertThat(service.list(USER,null,null,true,true,1,20).total()).isZero();
    }

    @Test
    void preservesReadAccessButLocksOnlyAdjustmentWrites() {
        activate();
        assertThat(access.requireReadable(ADMIN, ADJUSTMENT).archived()).isTrue();
        assertThatThrownBy(() -> access.lockWritable(ADMIN, ADJUSTMENT)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> files.replace(ADMIN, ADJUSTMENT, Map.of())).isInstanceOf(ApiException.class);
        assertThat(access.lockWritable(ADMIN, new ObjectKey(TargetType.ISSUE, 927003)).archived()).isFalse();
    }
}
