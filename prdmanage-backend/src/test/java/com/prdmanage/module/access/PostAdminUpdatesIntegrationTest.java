package com.prdmanage.module.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named="PRD_RBAC_IT",matches="true")
class PostAdminUpdatesIntegrationTest extends PostUpdateFixture {
    private JsonNode send(String resource,Map<String,?> payload,boolean old,int code) throws Exception {
        var request=old?put("/api/"+resource):post("/api/"+resource);
        if(payload!=null) request.contentType("application/json").content(json.writeValueAsBytes(payload));
        var response=perform(request).andReturn().getResponse();
        assertThat(response.getStatus()).as(resource+" "+response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo(code);
        assertThat(response.getHeader("Content-Disposition")).isNull();
        return json.readTree(response.getContentAsByteArray()).path("data");
    }

    private void reject(String path,Map<String,?> data) throws Exception {
        send(path,data,true,405);
        actor(EDIT);
        send(path,data,false,path.startsWith("inbox/")?404:403);
        actor(ADMIN);
    }

    private int count(String sql,Object... params){return db.queryForObject(sql,Integer.class,params);}

    private int audits(String type,long target,String action){
        return count("SELECT COUNT(*) FROM t_operation_log WHERE actor_id=? AND target_type=? AND target_id=? AND action=?",
                ADMIN,type,target,action);
    }

    private void update(String path,Map<String,?> data,String type,long id,String action) throws Exception {
        String table="t_"+type.toLowerCase(java.util.Locale.ROOT);
        String version="SELECT version FROM "+table+" WHERE id=?";
        String rows="SELECT COUNT(*) FROM "+table;
        int total=count(rows);
        int previous=count(version,id);
        reject(path,data);
        assertThat(count(version,id)).isEqualTo(previous);
        assertThat(audits(type,id,action)).isZero();
        send(path,data,false,200);
        send(path,data,false,409);
        assertThat(count(version,id)).isEqualTo(previous+1);
        assertThat(count(rows)).isEqualTo(total);
        assertThat(audits(type,id,action)).isOne();
    }

    @Test void departmentDetailsMoveAndRoleBindings() throws Exception {
        db.update("""
            INSERT INTO t_department(id,dept_no,name,status,create_time,update_time)
            VALUES(981050,'POST-PARENT','parent','ACTIVE',NOW(),NOW())
            """);
        String path="departments/981040";
        update(path,Map.of("deptNo","POST-IT-981040","name","updated","status","ACTIVE","version","0"),
                "DEPARTMENT",981040,"UPDATE");
        update(path+"/parent",Map.of("parentId","981050","version","1"),"DEPARTMENT",981040,"MOVE");
        update(path+"/roles",Map.of("roleIds",List.of("981042"),"version","2"),"DEPARTMENT",981040,"UPDATE_DEPARTMENT_ROLES");
        assertThat(count("SELECT COUNT(*) FROM t_department WHERE id=981040 AND name='updated' AND parent_id=981050")).isOne();
        assertThat(count("SELECT COUNT(*) FROM t_department_role WHERE department_id=981040 AND role_id=981042")).isOne();
    }

    @Test void dictionaryAndItemAreIndependentRows() throws Exception {
        db.update("""
            INSERT INTO t_dictionary(id,dict_code,name,status,create_time,update_time)
            VALUES (981050,'POST_TEST','fixture','ACTIVE',NOW(),NOW())
            """);
        db.update("""
            INSERT INTO t_dictionary_item(id,dictionary_id,item_code,label,status,create_time,update_time)
            VALUES (981051,981050,'POST_ITEM','fixture','ACTIVE',NOW(),NOW())
            """);
        String path="dictionaries/981050";
        update(path,Map.of("version","0","dictCode","POST_TEST","name","edited","status","ACTIVE"),
                "DICTIONARY",981050,"UPDATE");
        update(path+"/items/981051",Map.of("version","0","itemCode","POST_ITEM","label","changed","status","ACTIVE"),
                "DICTIONARY_ITEM",981051,"UPDATE");
        assertThat(count("SELECT COUNT(*) FROM t_dictionary WHERE id=981050 AND name='edited'")).isOne();
        assertThat(count("SELECT COUNT(*) FROM t_dictionary_item WHERE id=981051 AND label='changed'")).isOne();
    }

    @Test void userDetailsAndDirectRoles() throws Exception {
        String path="users/981042";
        update(path,Map.of("displayName","updated","departmentId","981040","version","0"),"USER",981042,"UPDATE");
        update(path+"/roles",Map.of("roleIds",List.of("981043"),"version","1"),"USER",981042,"UPDATE_USER_ROLES");
        assertThat(count("SELECT COUNT(*) FROM t_user WHERE id=981042 AND display_name='updated'")).isOne();
        assertThat(count("SELECT COUNT(*) FROM t_user_role WHERE user_id=981042 AND role_id=981043")).isOne();
        assertThat(count("SELECT COUNT(*) FROM t_user_role WHERE user_id=981042 AND role_id=981042")).isZero();
    }

    @Test void roleMembers() throws Exception {
        update("roles/981042/members",Map.of("version","0","departmentIds",List.of(),"userIds",List.of("981042","981043")),
                "ROLE",981042,"UPDATE_MEMBERS");
        assertThat(count("SELECT COUNT(*) FROM t_user_role WHERE user_id=981043 AND role_id=981042")).isOne();
        assertThat(audits("USER",981043,"UPDATE_USER_ROLES")).isOne();
    }

    @Test void moduleGrantReplayIsANoOp() throws Exception {
        String path="permissions/roles/981042/modules/ISSUE";
        var data=Map.of("menuVisible",true,"actions",List.of("VIEW","EDIT"),"scopeCode","SELF");
        reject(path,data);
        assertThat(audits("ROLE",981042,"UPDATE_PERMISSIONS")).isZero();
        assertThat(send(path,data,false,200)).isEqualTo(send(path,data,false,200));
        assertThat(audits("ROLE",981042,"UPDATE_PERMISSIONS")).isOne();
        assertThat(count("SELECT COUNT(*) FROM t_role_permission WHERE role_id=981042 AND module_code='ISSUE'")).isEqualTo(3);
        assertThat(count("SELECT COUNT(*) FROM t_role_data_scope WHERE role_id=981042 AND module_code='ISSUE' AND scope_code='SELF'")).isOne();
    }

    @Test void reviewRoleReplayAndConflict() throws Exception {
        db.update("UPDATE t_review_cutover SET activation_month='2026-11-01'");
        String path="performance/review-roles/members";
        var change=Map.of("userId","981042","roleCode","SUPPORT_MEMBER","version","0");
        var context=Map.of("mode","PRESET","effectiveMonth","2026-11",
                "cutoverVersion",Integer.toString(count("SELECT version FROM t_review_cutover WHERE id=1")));
        var data=Map.of("requestId","admin-post-roles","editContext",context,"changes",List.of(change));
        reject(path,data);
        assertThat(count("SELECT COUNT(*) FROM t_review_assignment WHERE user_id=981042")).isZero();
        var result=send(path,data,false,200);
        assertThat(send(path,data,false,200)).isEqualTo(result);
        send(path,Map.of("requestId","admin-post-roles","editContext",context,"changes",List.of(
                Map.of("userId","981042","roleCode","RD_MEMBER","version","0"))),false,409);
        send(path,Map.of("requestId","admin-post-roles2","editContext",context,"changes",List.of(change)),false,409);
        assertThat(count("SELECT COUNT(*) FROM t_review_assignment WHERE user_id=981042 AND role_id=-101 AND version=1")).isOne();
        assertThat(count("SELECT COUNT(*) FROM t_review_write_request WHERE actor_id=? AND action='ROLE_ASSIGN' AND state='SUCCEEDED'",ADMIN)).isOne();
    }

    @Test void onlyRecipientCanMarkReadOnce() throws Exception {
        db.update("""
            INSERT INTO t_comment(id,target_type,target_id,depth,author_id,body,state,client_request_id,request_digest,create_time,update_time)
            VALUES(981051,'ISSUE',981052,0,981042,JSON_ARRAY(),'ACTIVE','admin-post-comment',REPEAT('a',32),NOW(),NOW())
            """);
        db.update("""
            INSERT INTO t_inbox_message(id,recipient_id,actor_id,target_type,target_id,comment_id,reason_mask,create_time)
            VALUES(981050,981041,981042,'ISSUE',981052,981051,1,NOW())
            """);
        String path="inbox/981050/read";
        reject(path,null);
        assertThat(count("SELECT COUNT(*) FROM t_inbox_message WHERE id=981050 AND read_at IS NULL")).isOne();
        var message=send(path,null,false,200);
        assertThat(send(path,null,false,200)).isEqualTo(message);
        assertThat(count("SELECT COUNT(*) FROM t_inbox_message WHERE id=981050 AND read_at IS NOT NULL")).isOne();
    }
}
