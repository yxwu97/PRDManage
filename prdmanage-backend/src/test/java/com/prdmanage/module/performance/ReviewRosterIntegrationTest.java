package com.prdmanage.module.performance;

import static org.assertj.core.api.Assertions.*;

import com.prdmanage.common.*;
import com.prdmanage.module.performance.review.*;
import com.prdmanage.module.system.SystemDtos.UserWrite;
import com.prdmanage.module.system.UserService;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties={"prdmanage.review.history-grants=951000:2001-02:FIXTURE",
    "prdmanage.review.grants=951000:CALCULATE,951000:FREEZE"})
@Transactional
@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT", matches="true")
class ReviewRosterIntegrationTest {
    @DynamicPropertySource
    static void isolation(DynamicPropertyRegistry registry) {
        PerformanceIntegrationTest.isolation(registry);
    }

    @TestConfiguration
    static class PeriodClock {
        @Bean @Primary BusinessClock rosterClock() {
            return new BusinessClock() {
                @Override public LocalDate businessDate() { return LocalDate.of(2026,12,23); }
            };
        }
    }

    @Autowired JdbcTemplate db;
    @Autowired ReviewMembershipService members;
    @Autowired ReviewSheetMapper sheets;
    @Autowired ReviewPreviewService preview;
    @Autowired MonthlyReviewService reviews;
    @Autowired ReviewQueryService query;
    @Autowired ReviewFreezeService freeze;
    @Autowired ReviewRoleService roles;
    @Autowired UserService users;
    @Autowired BusinessClock clock;
    private static final CurrentUser ADMIN=new CurrentUser(951000,"rr-admin","测试管理员",true);
    private static final long OUTSIDE=951099;
    private long rd;
    private LocalDate month;

    @BeforeEach void prepare() {
        assertThat(db.queryForObject("SELECT DATABASE()",String.class)).isEqualTo("prdmanage_performance_it");
        month=clock.businessDate().withDayOfMonth(1);
        rd=db.queryForObject("SELECT id FROM t_department WHERE dept_no='ROOT'",Long.class);
        db.update("""
            INSERT INTO t_department(id,dept_no,name,status,create_time,update_time)
            VALUES(?,'RR-OUT','测试外部','ACTIVE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
            """,OUTSIDE);
        person(ADMIN.id(),rd,true);
        person(951001,rd,false);
        person(951002,OUTSIDE,false);
        person(951003,OUTSIDE,false);
        db.update("""
            INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
            VALUES(951003,?,-101,1,?,UTC_TIMESTAMP(3))
            """,month,ADMIN.id());
        db.update("""
            UPDATE t_review_cutover SET activation_month=?,state='ACTIVE',archive_batch='roster',check_summary=JSON_OBJECT('ok',true)
            WHERE id=1
            """,month);
    }

    private void person(long id,long department,boolean admin) {
        db.update("""
            INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time)
            VALUES(?,?,?,?,'ACTIVE',?,'locked','2001-01-01','2001-01-01')
            """,id,"rr-"+id,"名单样本"+id,department,admin);
    }

    @Test void previewAndSnapshotAgreeWithoutLimitingRoleAdministration() {
        person(951004,rd,false);
        person(951005,rd,false);
        db.update("UPDATE t_user SET hire_date=? WHERE id=951004",month.plusDays(1));
        db.update("UPDATE t_user SET employment_status='LEFT',departure_date=? WHERE id=951005",month.minusDays(1));
        var page=(PageResult<?>)preview.list(ADMIN,month,null,"名单样本",1,10).get("page");
        assertThat(page.total()).isEqualTo(2);
        assertThat(roles.members(ADMIN,month.toString().substring(0,7),null,"名单样本",null,1,10).total()).isEqualTo(6);
        assertThatThrownBy(()->preview.sheet(ADMIN,month,951002)).isInstanceOf(ApiException.class);
        assertThat(preview.sheet(ADMIN,month,951003)).containsEntry("roleCode","SUPPORT_MEMBER");
        var roster=members.snapshot(month);
        assertThat(roster).containsKeys(951001L,951003L)
                .doesNotContainKeys(ADMIN.id(),951002L,951004L,951005L);
    }

    @Test void currentMonthReplacesOnlyTheAssignmentAndRetainsAnExitedMembersHistory() {
        assertThat(members.snapshot(month)).containsEntry(951001L,null).containsEntry(951003L,"SUPPORT_MEMBER");
        sheets.create(month,1,"2");
        move(951001,OUTSIDE);
        db.update("""
            INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
            VALUES(951001,?,-103,1,?,UTC_TIMESTAMP(3)),(951002,?,-102,1,?,UTC_TIMESTAMP(3))
            """,month,ADMIN.id(),month,ADMIN.id());
        db.update("UPDATE t_review_assignment SET role_id=NULL,version=2 WHERE user_id=951003");
        assertThat(members.snapshot(month)).containsEntry(951001L,"RD_MEMBER")
                .containsEntry(951002L,"SUPPORT_LEAD").doesNotContainKey(951003L);
        assertThat(db.queryForObject("SELECT department_id FROM t_review_member WHERE month=? AND user_id=951001",
                Long.class,month)).isEqualTo(rd);
        sheets.create(month,2,"2");
        sheets.requireRoster(month,2);
        assertThatThrownBy(()->sheets.requireRoster(month,1)).isInstanceOf(ApiException.class);
        db.update("UPDATE t_review_assignment SET role_id=-104,version=3 WHERE user_id=951003");
        db.update("UPDATE t_review_assignment SET role_id=NULL,version=2 WHERE user_id=951001");
        assertThat(members.snapshot(month)).containsEntry(951003L,"RD_LEAD").containsEntry(951001L,null);
        sheets.create(month,3,"2");
        assertThat(db.queryForList("SELECT role_id FROM t_review_sheet WHERE month=? AND user_id=951003 ORDER BY revision",
                Integer.class,month)).containsExactly(-101,-104);
    }

    @Test void anUnexpectedSheetForAnExitedPersonIsCorruption() {
        members.snapshot(month);
        sheets.create(month,1,"2");
        db.update("UPDATE t_review_member SET in_roster=0 WHERE month=? AND user_id=951003",month);
        assertThatThrownBy(()->sheets.requireRoster(month,1)).isInstanceOf(ApiException.class);
    }

    private void move(long id,long department) {
        var current=users.get(id);
        users.update(id,new UserWrite(current.displayName(),department,null,null,null,null,
                current.version(),null,null,null,null),ADMIN.id());
    }

    @Test void profileChangesOnlyAffectFollowingMonthsEvenWithDelayedFirstCalculation() {
        move(951001,OUTSIDE);
        move(951002,rd);
        assertThatThrownBy(()->preview.sheet(ADMIN,month,951002)).isInstanceOf(ApiException.class);
        assertThat(preview.sheet(ADMIN,month,951001)).containsEntry("state","PENDING");
        assertThat(members.snapshot(month.plusMonths(1))).containsKey(951002L).doesNotContainKey(951001L);
        assertThat(members.snapshot(month)).containsKey(951001L).doesNotContainKey(951002L);
        assertThat(db.queryForObject("SELECT department_id FROM t_review_member WHERE month=? AND user_id=951001",
                Long.class,month)).isEqualTo(rd);
        move(951001,rd);
        assertThat(members.snapshot(month)).containsKey(951001L).doesNotContainKey(951002L);
    }

    @Test void unknownOriginalDepartmentIsNotAssertedFromTodaysProfile() {
        db.update("UPDATE t_user SET update_time='2026-12-02' WHERE id=951001");
        assertThat(preview.sheet(ADMIN,month,951001)).containsEntry("reason","月初人员归属待核");
        assertThat(members.snapshot(month)).containsKey(951001L);
        assertThat(db.queryForObject("""
            SELECT COUNT(*) FROM t_review_member WHERE month=? AND user_id=951001 AND roster_verified=0
                AND department_id IS NULL AND role_id IS NULL
            """,Integer.class,month)).isOne();
    }

    @ParameterizedTest
    @ValueSource(booleans={false,true})
    void assigningARoleClearsOnlyTheMissingRoleReason(boolean verified) {
        // Use a closed month with a role change awaiting reconciliation so freeze can otherwise succeed.
        var m=LocalDate.of(2001,2,1);
        db.update("UPDATE t_review_cutover SET activation_month=?,rule_version='2' WHERE id=1",m);
        db.update("UPDATE t_review_assignment SET effective_month=? WHERE user_id=951003",m);
        db.update("UPDATE t_user SET update_time='2001-02-02' WHERE id=951003");
        if (!verified) db.update("UPDATE t_user SET update_time='2001-02-02' WHERE id=951001");
        var initial=reviews.calculate(ADMIN,m,Map.of("requestId","roster-initial"));
        assertThat(initial.path("pendingCount").asInt()).isOne();
        var missing=verified?"未分配绩效角色":"月初人员归属待核，未分配绩效角色";
        assertThat(query.sheet(ADMIN,m,951001,"1")).containsEntry("reason",missing).containsEntry("state","PENDING");
        assertThat(listed(m)).containsEntry("reason",missing).containsEntry("state","PENDING");
        // Already assigned on first publication: no independent roster issue was raised for this person.
        assertThat(query.sheet(ADMIN,m,951003,"1")).containsEntry("state","READY").doesNotContainKey("reason");

        db.update("""
            INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
            VALUES(951001,?,-101,1,?,UTC_TIMESTAMP(3))
            """,m,ADMIN.id());
        db.update("INSERT INTO t_review_refresh(month,role_seq) VALUES(?,1)",m);
        var result=reviews.calculate(ADMIN,m,Map.of("requestId","roster-supplement","revision","1"));
        assertThat(result.path("pendingCount").asInt()).isEqualTo(verified?0:1);
        assertThat(result.path("state").asText()).isEqualTo(verified?"READY":"PENDING");
        var sheet=query.sheet(ADMIN,m,951001,"2");
        var listed=listed(m);
        for (var row:java.util.List.of(sheet,listed)) {
            assertThat(row).containsEntry("roleCode","SUPPORT_MEMBER").containsEntry("state",verified?"READY":"PENDING");
            assertThat(((Map<?,?>)row.get("scores")).get("SUPPORT")).isNotNull();
            if (verified) assertThat(row).doesNotContainKey("reason");
            else assertThat(row).containsEntry("reason","月初人员归属待核").containsEntry("total",null);
        }
        var command=Map.of("requestId","roster-freeze","revision","2","version","2");
        if (verified) assertThat(freeze.freeze(ADMIN,m,command).path("periodState").asText()).isEqualTo("FROZEN");
        else assertThatThrownBy(()->freeze.freeze(ADMIN,m,command)).isInstanceOf(ApiException.class).hasMessageContaining("待核");
    }

    @SuppressWarnings("unchecked")
    private Map<String,Object> listed(LocalDate m) {
        var response=(Map<?,?>)query.list(ADMIN,m,null,"rr-951001",1,10);
        var page=(PageResult<?>)response.get("page");
        assertThat(page.total()).isOne();
        return (Map<String,Object>)page.items().get(0);
    }
}
