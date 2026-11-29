package com.prdmanage.module.integration;

import static com.prdmanage.module.integration.IntegrationTypes.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.TargetType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class InstalledDeviceMapper {
    private static final String FROM = """
            FROM t_installed_device d JOIN t_integration_project p ON p.id=d.project_id
            JOIN t_device_model model ON model.id=d.device_model_id
            """;
    private static final String SELECT = """
            SELECT d.*,p.name AS project_name,model.name AS model_name,model.model_no,
                   CAST(d.ip_addresses AS CHAR) AS ip_json
            """;
    private static final TypeReference<List<String>> IP_LIST = new TypeReference<>() {};
    private final JdbcClient jdbc;
    private final ObjectMapper json;

    InstalledDeviceMapper(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    IntegrationQuery selection(CurrentUser actor, ObjectAccessService access, long project, DeviceFilter filter) {
        var query = new IntegrationQuery();
        query.scope(access.scope(actor, TargetType.INTEGRATION_PROJECT, "p"), "project_");
        query.scope(access.scope(actor, TargetType.DEVICE_MODEL, "model"), "model_");
        query.where("d.project_id=:project", "project", project);
        if (filter.deviceModelId() != null) query.where("d.device_model_id=:model", "model", filter.deviceModelId());
        if (filter.status() != null) query.where("d.status=:status", "status", filter.status().name());
        if (IntegrationChecks.optional(filter.serialNo()) != null) query.where("d.serial_no=:serial", "serial", filter.serialNo().strip());
        if (IntegrationChecks.optional(filter.q()) != null) {
            query.where("(d.name LIKE :q ESCAPE '!' OR d.location LIKE :q ESCAPE '!'"
                            + " OR model.name LIKE :q ESCAPE '!' OR model.model_no LIKE :q ESCAPE '!')",
                    "q", IntegrationQuery.like(filter.q()));
        }
        if (filter.warrantyFrom() != null || filter.warrantyTo() != null) {
            query.where("p.archived_at IS NULL AND p.status='ACCEPTED' AND d.status='ACTIVE'");
        }
        if (filter.warrantyFrom() != null) query.where("d.warranty_expires_on>=:warrantyFrom", "warrantyFrom", filter.warrantyFrom());
        if (filter.warrantyTo() != null) query.where("d.warranty_expires_on<=:warrantyTo", "warrantyTo", filter.warrantyTo());
        return query;
    }

    List<InstalledDevice> list(IntegrationQuery query, String sort, long offset, int limit) {
        var order = IntegrationQuery.sort(sort, Map.of("name","d.name","serialNo","d.serial_no",
                "updateTime","d.update_time","warrantyExpiresOn","d.warranty_expires_on"), "d");
        return query.bind(jdbc, SELECT + FROM + query.where() + " ORDER BY " + order + " LIMIT :limit OFFSET :offset")
                .param("limit", limit).param("offset", offset).query(DeviceRow.class).list()
                .stream().map(this::decode).toList();
    }

    int count(IntegrationQuery query) {
        return query.bind(jdbc, "SELECT COUNT(*) " + FROM + query.where()).query(Integer.class).single();
    }

    Optional<InstalledDevice> find(long project, long id) {
        return jdbc.sql(SELECT + FROM + " WHERE d.project_id=:project AND d.id=:id")
                .param("project", project).param("id", id).query(DeviceRow.class).optional().map(this::decode);
    }

    Optional<Long> lockVersion(long project, long id) {
        return jdbc.sql("SELECT version FROM t_installed_device WHERE project_id=:project AND id=:id FOR UPDATE")
                .param("project", project).param("id", id).query(Long.class).optional();
    }

    List<WarrantyRule> warrantyRules(long project) {
        return jdbc.sql("""
                SELECT id,warranty_duration,warranty_unit,warranty_expires_on
                FROM t_installed_device WHERE project_id=:project ORDER BY id FOR UPDATE
                """).param("project", project).query(WarrantyRule.class).list();
    }

    void setExpiry(long project, long id, LocalDate expiry, LocalDateTime now) {
        IntegrationChecks.updated(jdbc.sql("""
                UPDATE t_installed_device SET warranty_expires_on=:expiry,update_time=:now,version=version+1
                WHERE project_id=:project AND id=:id
                """).param("project", project).param("id", id).param("expiry", expiry).param("now", now).update());
    }

    long create(long project, DeviceWrite data, LocalDate expiry, LocalDateTime now) {
        var key = new GeneratedKeyHolder();
        fields("""
                INSERT INTO t_installed_device(project_id,device_model_id,name,location,customization,installed_on,
                    serial_no,ip_addresses,status,warranty_duration,warranty_unit,warranty_rule_source,warranty_expires_on,
                    description,create_time,update_time)
                VALUES(:project,:model,:name,:location,:customization,:installed,:serial,:addresses,:status,:duration,
                    :unit,:rule,:expiry,:description,:now,:now)
                """, project, data, expiry, now).update(key, "id");
        return key.getKey().longValue();
    }

    void update(long project, long id, DeviceWrite data, LocalDate expiry, LocalDateTime now) {
        IntegrationChecks.updated(fields("""
                UPDATE t_installed_device SET device_model_id=:model,name=:name,location=:location,
                    customization=:customization,installed_on=:installed,serial_no=:serial,ip_addresses=:addresses,
                    status=:status,warranty_duration=:duration,warranty_unit=:unit,warranty_rule_source=:rule,
                    warranty_expires_on=:expiry,description=:description,update_time=:now,version=version+1
                WHERE project_id=:project AND id=:id AND version=:version
                """, project, data, expiry, now).param("id", id).param("version", data.version()).update());
    }

    private JdbcClient.StatementSpec fields(String sql, long project, DeviceWrite data, LocalDate expiry, LocalDateTime now) {
        return jdbc.sql(sql).param("project", project).param("model", data.deviceModelId()).param("name", data.name().strip())
                .param("location", IntegrationChecks.optional(data.location()))
                .param("customization", IntegrationChecks.optional(data.customization())).param("installed", data.installedOn())
                .param("serial", IntegrationChecks.optional(data.serialNo()))
                .param("addresses", encode(DeviceAddresses.normalize(data.ipAddresses())))
                .param("status", data.status().name()).param("duration", data.warrantyDuration())
                .param("unit", (data.warrantyUnit() == null ? WarrantyUnit.MONTH : data.warrantyUnit()).name())
                .param("rule", IntegrationChecks.optional(data.warrantyRuleSource())).param("expiry", expiry)
                .param("description", IntegrationChecks.optional(data.description())).param("now", now);
    }

    void delete(long project, long id, long version) {
        IntegrationChecks.updated(jdbc.sql("DELETE FROM t_installed_device WHERE project_id=:project AND id=:id AND version=:version")
                .param("project", project).param("id", id).param("version", version).update());
    }

    private String encode(List<String> addresses) {
        try {
            return json.writeValueAsString(addresses);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("无法保存设备 IP 地址", failure);
        }
    }

    private InstalledDevice decode(DeviceRow row) {
        if (row.ipJson() == null) return row.device(List.of());
        try {
            var addresses = json.readValue(row.ipJson(), IP_LIST);
            return row.device(addresses == null ? List.of() : addresses);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("无法读取设备 IP 地址", failure);
        }
    }

    record WarrantyRule(long id, Integer warrantyDuration, WarrantyUnit warrantyUnit, LocalDate warrantyExpiresOn) {}
}
