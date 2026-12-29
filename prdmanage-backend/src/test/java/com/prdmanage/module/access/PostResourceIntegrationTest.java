package com.prdmanage.module.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.CurrentUser;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@Transactional
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named="PRD_RBAC_IT",matches="true")
abstract class PostUpdateFixture {
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @DynamicPropertySource static void isolate(DynamicPropertyRegistry registry) {
        RbacAuthorizationIntegrationTest.isolate(registry);
    }
    static final long ADMIN=981041, CREATE=981042, EDIT=981043, EXPORT=981044;

    @BeforeEach void fixture() {
        assertThat(db.queryForObject("SELECT DATABASE()",String.class)).isEqualTo("prdmanage_rbac_it");
        db.update("""
            INSERT INTO t_department(id,dept_no,name,status,create_time,update_time)
            VALUES(981040,'POST-IT-981040','POST isolated','ACTIVE',NOW(),NOW())
            """);
        for(long user:List.of(ADMIN,CREATE,EDIT,EXPORT)) {
            db.update("""
                INSERT INTO t_user(id,user_no,display_name,department_id,password_hash,status,is_system_admin,create_time,update_time)
                VALUES (?,?,'POST fixture',981040,'locked','ACTIVE',?,NOW(),NOW())
                """,user,"post"+user,user==ADMIN);
            db.update("""
                INSERT INTO t_role(id,role_code,name,role_source,status,create_time,update_time)
                VALUES(?,?,?,'CUSTOM','ACTIVE',NOW(),NOW())
                """,user,"POST_IT_"+user,"POST role "+user);
            db.update("INSERT INTO t_user_role(user_id,role_id,create_time) VALUES(?,?,NOW())",user,user);
        }
        actor(ADMIN);
    }

    void actor(long user) {
        var actor=new CurrentUser(user,"post"+user,"POST fixture",user==ADMIN);
        var grants=user==ADMIN?List.of(new SimpleGrantedAuthority("ROLE_SYSTEM_ADMIN")):List.<SimpleGrantedAuthority>of();
        identity=authentication(UsernamePasswordAuthenticationToken.authenticated(actor,null,grants));
    }
    private RequestPostProcessor identity;
    ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.with(identity));
    }

    void grant(long user,String module,String action) {
        db.update("""
            INSERT INTO t_role_permission(role_id,module_code,permission_kind,permission_code,create_time)
            VALUES (?,?,'MENU','VISIBLE',NOW()),(?,?,'ACTION','VIEW',NOW()),(?,?,'ACTION',?,NOW())
            """,user,module,user,module,user,module,action);
        db.update("""
            INSERT INTO t_role_data_scope(role_id,module_code,scope_code,create_time,update_time)
            VALUES (?,?,'ALL',NOW(),NOW())
            """,user,module);
    }

    long seed() {
        long customer=db.queryForObject("""
            SELECT MIN(i.id) FROM t_dictionary_item i JOIN t_dictionary d ON d.id=i.dictionary_id
            WHERE d.dict_code='CUSTOMER_TYPE' AND i.status='ACTIVE'
            """,Long.class);
        db.update("""
            INSERT INTO t_rd_project(id,project_no,name,manager_id,project_type,development_type,project_size,status,
                create_time,update_time) VALUES (981041,'POST-P','fixture',981043,'SOFTWARE','ITERATION','SMALL',
                'IN_PROGRESS',NOW(),NOW())
            """);
        db.update("""
            INSERT INTO t_rd_task(id,project_id,task_no,name,status,create_time,update_time)
            VALUES (981041,981041,'POST-T','fixture','NOT_STARTED',NOW(),NOW())
            """);
        db.update("INSERT INTO t_rd_task_participant(task_id,role,user_id,create_time) VALUES (981041,'OWNER',981043,NOW())");
        db.update("""
            INSERT INTO t_issue(id,issue_no,title,type,status,proposed_by,proposed_on,problem_html,create_time,update_time)
            VALUES (981041,'POST-I','fixture','REQUIREMENT','IN_PROGRESS',981043,CURRENT_DATE(),'test',NOW(),NOW())
            """);
        db.update("INSERT INTO t_issue_participant(issue_id,user_id,role,create_time) VALUES(981041,981043,'OWNER',NOW())");
        db.update("""
            INSERT INTO t_product(id,product_no,name,status,create_time,update_time)
            VALUES (981041,'POST-H','fixture','ACTIVE',NOW(),NOW())
            """);
        db.update("""
            INSERT INTO t_device_model(id,product_id,name,model_no,status,create_time,update_time)
            VALUES (981041,981041,'fixture','POST-D','UNRELEASED',NOW(),NOW())
            """);
        db.update("""
            INSERT INTO t_integration_project(id,project_no,name,customer_type_item_id,project_type,status,
                create_time,update_time) VALUES (981041,'POST-J','fixture',?,'LIBRARY','IN_PROGRESS',NOW(),NOW())
            """,customer);
        db.update("""
            INSERT INTO t_presales_support(id,support_no,title,status,proposed_by,proposed_on,requirement_html,
                create_time,update_time) VALUES (981041,'POST-S','fixture','UNASSIGNED',981043,CURRENT_DATE(),
                'test',NOW(),NOW())
            """);
        return customer;
    }
}

@EnabledIfEnvironmentVariable(named="PRD_RBAC_IT",matches="true")
class PostResourceIntegrationTest extends PostUpdateFixture {
    private static final Map<String,String> CSV=Map.of("scope","FILTERED_ALL","format","CSV");

    @Test void oldMethodAndMalformedPostFailAcrossEveryConcretePath() throws Exception {
        var rows=new BufferedReader(new InputStreamReader(Objects.requireNonNull(
                getClass().getResourceAsStream("/post-only-routes.tsv")),java.nio.charset.StandardCharsets.UTF_8));
        int count=0;
        for (String row:rows.lines().toList()){
            String route=row.split("\t")[1];
            var matches=java.util.regex.Pattern.compile("\\{resource:([^}]+)}").matcher(route);
            for(String resource:matches.find()?matches.group(1).split("\\|"):new String[]{""}){
                String path=route.replaceAll("\\{resource:[^}]+}",resource).replace("{month}","2026-12")
                        .replace("{moduleCode}","ISSUE").replaceAll("\\{[^}]+}","981041");
                perform(put(path).contentType("application/json").content("{}")).andExpect(status().is(405));
                var response=perform(post(path).contentType("application/json").content("{"))
                        .andReturn().getResponse();
                assertThat(response.getStatus()).as(path).isIn(400,422,403,404);
                count++;
            }
        }
        assertThat(count).isEqualTo(48);
    }

    @Test void creationDoesNotGrantEditOrExport() throws Exception {
        grant(CREATE,"RD_PROJECT","CREATE");
        actor(CREATE);
        String base="/api/rd-projects";
        var create=Map.of("projectNo","POST-NEW","name","created","projectType","SOFTWARE",
                "developmentType","ITERATION","projectSize","SMALL");
        var response=perform(post(base).contentType("application/json").content(json.writeValueAsBytes(create)))
                .andExpect(status().isOk()).andReturn().getResponse();
        String id=json.readTree(response.getContentAsByteArray()).at("/data/id").asText();
        assertThat(id).matches("[0-9]+");
        perform(post(base+"/"+id).contentType("application/json").content(editBody("rd-projects",0)))
                .andExpect(status().isForbidden());
        download(base+"/exports",CSV,403);
        assertThat(db.queryForObject("SELECT version FROM t_rd_project WHERE id=?",Long.class,id)).isZero();
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM t_operation_log WHERE actor_id=? AND target_id=? AND action='CREATE'
                """,Integer.class,CREATE,id)).isOne();
    }

    private byte[] editBody(String resource,long customer) throws Exception {
        Map<String,Object> input=switch(resource){
            case "roles" -> Map.of("roleCode","POST_IT_981041","name","changed","version","0");
            case "issues","presales-supports" -> Map.of("title","changed","version","0");
            case "tasks" -> Map.of("name","changed","version","0");
            case "rd-projects" -> Map.of("name","changed","version","0","managerId",Long.toString(EDIT),"projectType","SOFTWARE",
                "developmentType","ITERATION","projectSize","SMALL");
            case "integration-projects" -> Map.of("name","changed","version","0","customerTypeItemId",Long.toString(customer),
                "projectType","LIBRARY");
            case "device-models" -> Map.of("name","changed","version","0","productId",Long.toString(ADMIN),
                "modelNo","POST-D","status","UNRELEASED");
            default -> throw new IllegalArgumentException(resource);
        };
        return json.writeValueAsBytes(input);
    }

    private void download(String url,Map<String,String> payload,int code) throws Exception {
        var call=perform(post(url).contentType("application/json").content(json.writeValueAsBytes(payload)))
                .andExpect(status().is(code)).andReturn();
        if(code==200){
            var out=mvc.perform(asyncDispatch(call)).andExpect(status().isOk()).andReturn().getResponse();
            assertThat(out.getContentType()).startsWith("text/csv");
            assertThat(out.getHeader("Content-Disposition")).contains("attachment").contains(".csv");
            assertThat(out.getContentAsByteArray()).isNotEmpty();
        } else assertThat(call.getResponse().getHeader("Content-Disposition")).isNull();
    }

    @ParameterizedTest(name="{0} separates update from create and export")
    @CsvSource({"rd-projects,RD_PROJECT,t_rd_project","tasks,RD_TASK,t_rd_task",
        "issues,ISSUE,t_issue","device-models,DEVICE_MODEL,t_device_model","roles,ROLE,t_role",
        "integration-projects,INTEGRATION_PROJECT,t_integration_project","presales-supports,PRESALES_SUPPORT,t_presales_support"})
    void editAndExportDispatchIndependently(String resource,String module,String table) throws Exception {
        byte[] data=editBody(resource,seed());
        boolean roles=resource.equals("roles");
        String base="/api/"+resource;
        String path=base+"/"+ADMIN;
        String count="SELECT COUNT(*) FROM "+table;
        String version="SELECT version FROM "+table+" WHERE id=981041";
        int expected=db.queryForObject(count,Integer.class);
        var generic=Map.of("resource",resource,"scope","FILTERED_ALL","format","CSV");
        if(!roles){
            grant(CREATE,module,"CREATE");
            grant(EDIT,module,"EDIT");
            grant(EXPORT,module,"EXPORT");
            if(resource.equals("device-models")) {
                // Editing a linked device also requires read-only access to the hardware product.
                db.update("""
                    INSERT INTO t_role_permission(role_id,module_code,permission_kind,permission_code,create_time)
                    VALUES (?, 'PRODUCT','MENU','VISIBLE',NOW()),(?,'PRODUCT','ACTION','VIEW',NOW())
                    """,EDIT,EDIT);
                db.update("""
                    INSERT INTO t_role_data_scope(role_id,module_code,scope_code,create_time,update_time)
                    VALUES (?, 'PRODUCT','ALL',NOW(),NOW())
                    """,EDIT);
            }
        }
        actor(CREATE);
        perform(post(path).contentType("application/json").content(data)).andExpect(status().isForbidden());
        actor(EDIT);
        download(base+"/exports",CSV,403);
        download("/api/exports",generic,403);
        if(!roles){
            String create=resource.equals("tasks")?"/api/rd-projects/981041/tasks":base;
            perform(post(create).contentType("application/json").content(data)).andExpect(status().isForbidden());
        }
        actor(EXPORT);
        perform(post(path).contentType("application/json").content(data)).andExpect(status().isForbidden());
        if(roles) {
            download(base+"/exports",CSV,403);
            actor(ADMIN);
        }
        download(base+"/exports",CSV,200);
        download("/api/exports",generic,200);
        String exports="SELECT COUNT(*) FROM t_operation_log WHERE actor_id=? AND action='EXPORT_REQUESTED'";
        assertThat(db.queryForObject(exports,Integer.class,roles?ADMIN:EXPORT)).isEqualTo(2);
        actor(roles?ADMIN:EDIT);
        perform(put(path).contentType("application/json").content(data)).andExpect(status().is(405));
        String updates="SELECT COUNT(*) FROM t_operation_log WHERE target_id=981041 AND actor_id BETWEEN 981041 AND 981044";
        assertThat(db.queryForObject(updates,Integer.class)).isZero();
        assertThat(db.queryForObject(version,Long.class)).isZero();
        var edit=perform(post(path).contentType("application/json").content(data)).andReturn().getResponse();
        assertThat(edit.getStatus()).as(resource+" "+edit.getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(200);
        assertThat(edit.getContentType()).startsWith("application/json");
        assertThat(edit.getHeader("Content-Disposition")).isNull();
        perform(post(path).contentType("application/json").content(data)).andExpect(status().isConflict());
        assertThat(db.queryForObject(updates,Integer.class)).isOne();
        assertThat(db.queryForObject(version,Long.class)).isOne();
        assertThat(db.queryForObject(count,Integer.class)).isEqualTo(expected);
        assertThat(db.queryForObject(exports,Integer.class,roles?ADMIN:EXPORT)).isEqualTo(2);
    }
}
