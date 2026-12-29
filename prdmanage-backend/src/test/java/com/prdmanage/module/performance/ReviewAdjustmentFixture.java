package com.prdmanage.module.performance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.CurrentUser;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@Transactional
@SpringBootTest
@AutoConfigureMockMvc(addFilters=false)
@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
abstract class ReviewAdjustmentFixture {
    static final String BASE="/api/performance/reviews/2025-05/adjustments";
    static final String CONTEXT="/api/performance-adjustments/context";
    static final String MEMBER="9007199254741602";
    static final CurrentUser ADMIN=new CurrentUser(9651001,"adj-admin","调整管理员",true);
    static final CurrentUser LEAD=new CurrentUser(9651002,"adj-lead","调整组长",false);

    @DynamicPropertySource static void isolation(DynamicPropertyRegistry props) { PerformanceIntegrationTest.isolation(props); }
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @BeforeEach void fixture() {
        assertThat(db.queryForObject("SELECT DATABASE()",String.class)).isEqualTo("prdmanage_performance_it");
        db.update("""
            UPDATE t_review_cutover SET activation_month='2025-04-01',state='ACTIVE',
                archive_batch='test',check_summary=JSON_OBJECT('ok',true)
            """);
        db.update("INSERT INTO t_review_period(month,cutoff_date,revision,rule_version) VALUES('2025-05-01','2025-05-31',3,'1')");
        db.update("""
            INSERT INTO t_department(id,parent_id,dept_no,name,status,create_time,update_time)
            SELECT 9651011,id,'adj-parent','调整范围测试','ACTIVE',NOW(),NOW() FROM t_department WHERE dept_no='ROOT'
            """);
        db.update("""
            INSERT INTO t_department(id,parent_id,dept_no,name,status,create_time,update_time)
            VALUES(9651010,9651011,'adj-child','调整子部门','ACTIVE',NOW(),NOW())
            """);
        // ROOT inherits COLLABORATOR grants. Keep both test departments independent of those defaults.
        long root=9651011;
        db.update("""
            INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time)
            VALUES(?,?,?,?,'ACTIVE',1,'locked','2025-01-01','2025-01-01')
            """,ADMIN.id(),ADMIN.userNo(),ADMIN.displayName(),root);
        member(LEAD.id(),LEAD.userNo(),-102,root);
        member(Long.parseLong(MEMBER),"adj-member",-101,root);
        member(9651003,"adj-unassigned",null,root);
        member(9651004,"adj-rd",-103,9651010);
        db.update("""
            INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
            VALUES(9651002,'2025-05-01',-102,1,9651001,NOW())
            """);
        db.update("""
            INSERT INTO t_role(id,role_code,name,role_source,status,create_time,update_time)
            VALUES(9651012,'TEST_ADJ_SCOPE','调整范围角色','CUSTOM','ACTIVE',NOW(),NOW())
            """);
        db.update("INSERT INTO t_user_role(user_id,role_id,create_time) VALUES(9651002,9651012,NOW())");
        grant("PERFORMANCE","DEPT_ONLY");
        grant("PERFORMANCE_ADJUSTMENT","DEPT_AND_SUB");
        authenticate(ADMIN);
    }

    void member(long user,String number,Integer role,long department) {
        db.update("""
            INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time)
            VALUES(?,?,'同名员工',?,'ACTIVE',0,'locked','2025-01-01','2025-01-01')
            """,user,number,department);
        db.update("""
            INSERT INTO t_review_member(month,user_id,role_id,department_id,display_name,scope_kind)
            VALUES('2025-05-01',?,?,?,'同名员工','PERSONAL')
            """,user,role,department);
        db.update("""
            INSERT INTO t_review_sheet(id,month,user_id,role_id,revision,state,total)
            VALUES(?,'2025-05-01',?,?,3,'PENDING',99)
            """,user,user,role);
    }

    void grant(String module,String scope) {
        db.update("""
            INSERT INTO t_role_permission(role_id,module_code,permission_kind,permission_code,create_time)
            VALUES (9651012,?,'ACTION','VIEW',NOW())
            """,module);
        db.update("""
            INSERT INTO t_role_data_scope(role_id,module_code,scope_code,create_time,update_time)
            VALUES (9651012,?,?,NOW(),NOW())
            """,module,scope);
    }

    void task(long id,String type,String key,String state,int days) {
        db.update("""
            INSERT INTO t_review_input(id,month,revision,source_type,source_key,state,planned_on,completed_on,overdue_days,label)
            VALUES(?,'2025-05-01',3,?,?,?,'2025-05-02','2025-05-04',?,'自动%_标题')
            """,id,type,key,state,days);
        db.update("""
            INSERT INTO t_review_task(sheet_id,indicator,input_id,scope_reason)
            VALUES(9651002,?,?,'PERSONAL')
            ""","RD_TASK".equals(type)?"RD":"SUPPORT",id);
    }

    void event(String key,String indicator,String kind) {
        db.update("""
            INSERT INTO t_review_event(sheet_id,event_key,indicator,kind,quantity,recognized_points,provider,evidence_ref,status)
            VALUES(9651002,?,?,?,1,?,'提供部门','凭证A','VERIFIED')
            """,key,indicator,kind,"PROPOSAL".equals(indicator)?0:null);
    }

    void authenticate(CurrentUser actor) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(actor,null,List.of()));
    }

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    // A transfer committed on the last day, followed by a different assignment next month.
    void pendingTransfer() {
        db.update("""
            INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
            VALUES(9007199254741602,'2025-05-01',-103,2,9651001,'2025-05-31 15:59:59'),
                  (9007199254741602,'2025-06-01',-101,3,9651001,'2025-06-01')
            ON DUPLICATE KEY UPDATE role_id=VALUES(role_id), version=VALUES(version)
            """);
        db.update("""
            INSERT INTO t_review_refresh(month,role_seq,applied_role_seq,state)
            VALUES ('2025-05-01',1,0,'BLOCKED')
            ON DUPLICATE KEY UPDATE role_seq=role_seq+1,state='BLOCKED'
            """);
    }

    JsonNode read(String url) throws Exception {
        var response=mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray()).required("data");
    }

    void reject(String url,int code) throws Exception {
        mvc.perform(get(url)).andExpect(status().is(code));
    }
}
