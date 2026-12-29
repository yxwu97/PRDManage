package com.prdmanage.module.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@EnabledIfEnvironmentVariable(named="PRD_RBAC_IT", matches="true")
class PostBusinessUpdatesIntegrationTest extends PostUpdateFixture {
    private static final String RD="/api/rd-projects/981041/";
    private static final String INTEGRATION="/api/integration-projects/981041/";

    @ParameterizedTest(name="{0} changes the comment without publishing another")
    @ValueSource(strings={"rd-projects","tasks","issues","presales-supports","products/hardware",
            "software-products","device-models","integration-projects","integration-tasks","performance-adjustments"})
    void commentUpdates(String resource) throws Exception {
        seed();
        db.update("""
            INSERT INTO t_software_product(id,product_no,name,software_type,status,create_time,update_time)
            VALUES (981041,'POST-SW','fixture','PLATFORM','ACTIVE',NOW(),NOW())
            """);
        db.update("""
            INSERT INTO t_integration_task(id,project_id,task_no,name,status,create_time,update_time)
            VALUES (981041,981041,'POST-IT','fixture','IN_PROGRESS',NOW(),NOW())
            """);
        db.update("""
            INSERT INTO t_performance_adjustment(id,user_id,assessment_month,module_type,business_id,adjustment_score,
                description,adjusted_by,adjusted_on,create_time,update_time)
            VALUES (981041,981043,'202505','RD_PROJECT',981041,-2,'fixture',981041,'2025-05-16',NOW(),NOW())
            """);
        String base="/api/"+resource+"/981041/comments";
        var published=write(base,Map.of("clientRequestId",UUID.randomUUID().toString(),
                "body",List.of(Map.of("type","text","text","original"))));
        long id=published.path("id").asLong();
        var result=versioned(base+"/"+id,Map.of("body",List.of(Map.of("type","text","text","edited"))),
                "t_comment",id,"COMMENT","UPDATE");
        assertThat(result.at("/body/0/text").asText()).isEqualTo("edited");
    }

    @ParameterizedTest(name="{0} updates exactly one record")
    @CsvSource({"contacts,t_integration_contact,INTEGRATION_CONTACT",
            "installed-devices,t_installed_device,INSTALLED_DEVICE",
            "tasks,t_integration_task,INTEGRATION_TASK"})
    void projectRecords(String resource,String table,String type) throws Exception {
        seed();
        String base=INTEGRATION+resource;
        var fields=new HashMap<String,Object>();
        fields.put("name","original");
        if(resource.equals("tasks")) fields.put("taskNo","POST-TASK");
        if(resource.equals("installed-devices")) {
            fields.put("deviceModelId","981041");
            fields.put("status","ACTIVE");
        }
        var created=write(base,fields);
        long id=created.path("id").asLong();
        fields.put("name","edited");
        var result=versioned(base+"/"+id,fields,table,id,type,"UPDATE");
        assertThat(result.path("name").asText()).isEqualTo("edited");
        assertThat(db.queryForObject("SELECT name FROM "+table+" WHERE id=?",String.class,id)).isEqualTo("edited");
    }

    @Test void projectPackage() throws Exception {
        seed();
        // Number allocation cannot run in the surrounding rollback-only fixture transaction.
        db.update("""
            INSERT INTO t_rd_task_package(id,project_id,package_no,name,issued_by,issued_on,create_time,update_time)
            VALUES (981041,981041,'POST-PACK','original',981041,CURRENT_DATE(),NOW(),NOW())
            """);
        var result=versioned(RD+"task-packages/981041",Map.of("name","edited"),
                "t_rd_task_package",ADMIN,"RD_TASK_PACKAGE","UPDATE");
        assertThat(result.path("name").asText()).isEqualTo("edited");
        assertThat(db.queryForObject("SELECT name FROM t_rd_task_package WHERE id=?",String.class,ADMIN)).isEqualTo("edited");
    }

    @Test void projectMove() throws Exception {
        seed();
        db.update("""
            INSERT INTO t_rd_project(id,project_no,name,project_type,development_type,project_size,status,
                create_time,update_time) VALUES (981042,'POST-PARENT','parent','SOFTWARE','ITERATION','SMALL',
                'IN_PROGRESS',NOW(),NOW())
            """);
        var result=versioned(RD+"parent",Map.of("parentId","981042"),"t_rd_project",ADMIN,"RD_PROJECT","MOVE");
        assertThat(result.path("parentId").asLong()).isEqualTo(CREATE);
        assertThat(db.queryForObject("SELECT parent_id FROM t_rd_project WHERE id=?",Long.class,ADMIN)).isEqualTo(CREATE);
    }

    @Test void projectMember() throws Exception {
        seed();
        write(RD+"members",Map.of("userId","981042","responsibility","original"));
        var update=Map.of("userId","981042","responsibility","edited");
        String path=RD+"members/981042";
        int rows=count("t_rd_project_member");
        rejectOld(path,update);
        // MemberWrite does not have a version. The identity in the body must agree with the URL.
        perform(post(path).servletPath(path).contentType("application/json").content(json.writeValueAsBytes(
                Map.of("userId","981043","responsibility","edited")))).andExpect(status().isUnprocessableEntity());
        assertThat(audit("RD_PROJECT",ADMIN,"UPDATE_MEMBER")).isZero();
        var result=write(path,update);
        assertThat(result.path("responsibility").asText()).isEqualTo("edited");
        assertThat(db.queryForObject("SELECT responsibility FROM t_rd_project_member WHERE project_id=? AND user_id=?",
                String.class,ADMIN,CREATE)).isEqualTo("edited");
        assertThat(count("t_rd_project_member")).isEqualTo(rows);
        assertThat(audit("RD_PROJECT",ADMIN,"UPDATE_MEMBER")).isOne();
    }

    private JsonNode versioned(String path,Map<String,?> fields,String table,long id,String type,String action)
            throws Exception {
        assertThat(id).as(path).isPositive();
        int rows=count(table);
        var payload=new HashMap<String,Object>(fields);
        payload.put("version","0");
        String version="SELECT version FROM "+table+" WHERE id=?";
        rejectOld(path,payload);
        assertThat(db.queryForObject(version,Long.class,id)).isZero();
        assertThat(audit(type,id,action)).isZero();
        var result=write(path,payload);
        assertThat(result.path("version").asLong()).as(path).isOne();
        perform(post(path).servletPath(path).contentType("application/json").content(json.writeValueAsBytes(payload)))
                .andExpect(status().isConflict());
        assertThat(db.queryForObject(version,Long.class,id)).isOne();
        assertThat(audit(type,id,action)).isOne();
        assertThat(count(table)).isEqualTo(rows);
        return result;
    }

    private void rejectOld(String path,Map<String,?> fields) throws Exception {
        perform(put(path).servletPath(path).contentType("application/json").content(json.writeValueAsBytes(fields)))
                .andExpect(status().isMethodNotAllowed());
    }

    private JsonNode write(String path,Map<String,?> fields) throws Exception {
        var response=perform(post(path).servletPath(path).contentType("application/json").content(json.writeValueAsBytes(fields)))
                .andReturn().getResponse();
        assertThat(response.getStatus()).as("%s %s",path,response.getContentAsString(StandardCharsets.UTF_8))
                .isEqualTo(200);
        assertThat(response.getContentType()).startsWith("application/json");
        assertThat(response.getHeader("Content-Disposition")).isNull();
        return json.readTree(response.getContentAsByteArray()).path("data");
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class);
    }

    private int audit(String type,long id,String action) {
        return db.queryForObject("""
            SELECT COUNT(*) FROM t_operation_log WHERE actor_id=? AND target_type=? AND target_id=? AND action=?
            """,Integer.class,ADMIN,type,id,action);
    }
}
