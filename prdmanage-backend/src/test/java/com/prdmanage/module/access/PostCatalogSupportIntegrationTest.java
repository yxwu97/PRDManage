package com.prdmanage.module.access;

import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@org.springframework.test.context.TestPropertySource(properties =
        "prdmanage.oa-sync.allowed-urls=http://127.0.0.1:28999/TuShu/getWorkflowInfo")
@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="PRD_RBAC_IT",matches="true")
class PostCatalogSupportIntegrationTest extends PostUpdateFixture {
    private void update(String uri, Map<String,?> data, String check, String expected) throws Exception {
        byte[] body = json.writeValueAsBytes(data);
        var original = db.queryForObject(check,String.class);
        Integer audits = db.queryForObject("SELECT COUNT(*) FROM t_operation_log WHERE actor_id=?",Integer.class,ADMIN);
        String path = "/api/"+uri;
        perform(put(path).servletPath(path).contentType("application/json").content(body)).andExpect(status().is(405));
        assertThat(db.queryForObject(check,String.class)).isEqualTo(original);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_operation_log WHERE actor_id=?",Integer.class,ADMIN)).isEqualTo(audits);
        perform(post(path).servletPath(path).contentType("application/json").content(body)).andExpect(status().isOk());
        assertThat(db.queryForObject(check,String.class)).as(uri).isEqualTo(expected).isNotEqualTo(original);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_operation_log WHERE actor_id=?",Integer.class,ADMIN)).isGreaterThan(audits);
    }

    @Test void catalogEdits() throws Exception {
        seed();
        db.update("""
            INSERT INTO t_software_product(id,product_no,name,software_type,status,create_time,update_time)
            VALUES(981041,'PSOFT','fixture','PLATFORM','ACTIVE',NOW(),NOW())
            """);
        db.update("""
            INSERT INTO t_software_version(id,software_product_id,version_no,create_time,update_time)
            VALUES(981041,981041,'1.0',NOW(),NOW())
            """);
        update("products/hardware/981041", Map.of("version","0","name","updated","status","ACTIVE"),
                "SELECT CONCAT(name,version) FROM t_product WHERE id=981041","updated1");
        update("software-products/981041",Map.of("version","0","name","updated","status","ACTIVE","softwareType","PLATFORM"),
                "SELECT CONCAT(name,version) FROM t_software_product WHERE id=981041","updated1");
        update("software-products/981041/versions/981041", Map.of("version","0","versionNo","1.1"),
                "SELECT CONCAT(version_no,version) FROM t_software_version WHERE id=981041","1.11");
        update("device-models/981041/compatibility/981041",Map.of("description","verified"),
                "SELECT COUNT(*) FROM t_device_version_compatibility WHERE device_model_id=981041 AND description='verified'","1");
    }

    @Test void imageAndThumbnail() throws Exception {
        seed();
        db.update("""
            INSERT INTO t_file(id,storage_key,original_name,upload_purpose,uploaded_by,state,create_time,update_time,media_type,size_bytes)
            VALUES(981041,'post-device.png','sample.png','DEVICE_IMAGE',981041,'BOUND',NOW(),NOW(),'image/png',123)
            """);
        db.update("INSERT INTO t_device_image(id,device_model_id,file_id,width_px,height_px,create_time) VALUES(981041,981041,981041,8,8,NOW())");
        update("device-models/981041/images/981041",Map.of("version","0","sortOrder",13),
                "SELECT sort_order FROM t_device_image WHERE id=981041","13");
        update("device-models/981041/thumbnail",Map.of("version","1","imageId","981041"),
                "SELECT CONCAT(thumbnail_image_id,version) FROM t_device_model WHERE id=981041","9810412");
    }

    private void readOnly(String uri, Map<String, ?> data, String query) throws Exception {
        byte[] body = json.writeValueAsBytes(data);
        var before = db.queryForObject(query, String.class);
        String path = "/api/" + uri;
        perform(put(path).servletPath(path).contentType("application/json").content(body)).andExpect(status().is(405));
        perform(post(path).servletPath(path).contentType("application/json").content(body))
                .andExpect(status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.data.errorCode").value("OA_SOURCE_READ_ONLY"));
        assertThat(db.queryForObject(query, String.class)).isEqualTo(before);
    }

    @Test void sameWorkOrderAndCustomer() throws Exception {
        seed();
        db.update("""
            INSERT INTO t_issue_oa_source(issue_id,danh,raw_rows,synced_at,content_hash,applied_values)
            VALUES(981041,'POST-I','[]',NOW(),REPEAT('1',64),'{}')
            """);
        readOnly("technical-support/operations/981041", Map.of("version","0","title","ops"),
                "SELECT CONCAT(title,version) FROM t_issue WHERE id=981041");
        readOnly("oa-sync/issues/981041/customer",Map.of("version","0","customerName",""),
                "SELECT version FROM t_issue WHERE id=981041");
    }

    @Test void supportCustomer() throws Exception {
        seed();
        db.update("""
            INSERT INTO t_presales_oa_source(support_id,danh,raw_rows,synced_at,content_hash,applied_values)
            VALUES(981041,'POST-S','[]',NOW(),REPEAT('1',64),'{}')
            """);
        readOnly("oa-sync/presales/981041/customer",Map.of("version","0","customerName",""),
                "SELECT version FROM t_presales_support WHERE id=981041");
    }

    @Test void settings() throws Exception {
        var priority = db.queryForObject("""
            SELECT MIN(i.id) FROM t_dictionary_item i JOIN t_dictionary d ON d.id=i.dictionary_id
            WHERE d.dict_code='ISSUE_PRIORITY' AND i.status='ACTIVE'
            """,String.class);
        String url="http://127.0.0.1:28999/TuShu/getWorkflowInfo";
        String issue="SELECT version FROM t_oa_sync_config WHERE id=1";
        String support="SELECT version FROM t_presales_oa_sync_config WHERE workflow_type='SER01'";
        long v=db.queryForObject(issue,Long.class);
        update("oa-sync/settings",Map.of("enabled",false,"startDate","2026-01-01","endpointUrl",url,
                "priorityItemId",priority,"timeoutSeconds",30,"version",Long.toString(v)),issue,Long.toString(v+1));
        v=db.queryForObject(support,Long.class);
        update("oa-sync/presales/settings",Map.of("enabled",false,"startDate","2026-01-03","endpointUrl",url,
                "timeoutSeconds",30,"version",Long.toString(v)),support,Long.toString(v+1));
    }

    @Test void legacyAdjustment() throws Exception {
        db.update("""
            INSERT INTO t_performance_adjustment(id,user_id,assessment_month,module_type,adjustment_score,description,
              adjusted_by,adjusted_on,create_time,update_time) VALUES(981041,981043,'202611','OTHER',2,'post',981041,CURRENT_DATE,NOW(),NOW())
            """);
        update("performance-adjustments/981041",Map.of("assessmentMonth","202611","moduleType","OTHER","userId","981043",
                "adjustmentScore",1,"description","updated","version","0"),
                "SELECT CONCAT(description,version) FROM t_performance_adjustment WHERE id=981041","updated1");
    }
}
