package com.prdmanage.module.integration;

import static com.prdmanage.module.integration.IntegrationTypes.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class IntegrationContactMapper {
    private final JdbcClient jdbc;

    IntegrationContactMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Contact> list(long project, long offset, int limit) {
        return jdbc.sql("SELECT * FROM t_integration_contact WHERE project_id=:project ORDER BY id LIMIT :limit OFFSET :offset")
                .param("project", project).param("limit", limit).param("offset", offset).query(Contact.class).list();
    }

    int count(long project) {
        return jdbc.sql("SELECT COUNT(*) FROM t_integration_contact WHERE project_id=:project")
                .param("project", project).query(Integer.class).single();
    }

    Optional<Contact> find(long project, long id, boolean lock) {
        return jdbc.sql("SELECT * FROM t_integration_contact WHERE project_id=:project AND id=:id" + (lock ? " FOR UPDATE" : ""))
                .param("project", project).param("id", id).query(Contact.class).optional();
    }

    long create(long project, ContactWrite data, LocalDateTime now) {
        var key = new GeneratedKeyHolder();
        fields("""
                INSERT INTO t_integration_contact(project_id,name,job_title,department_name,phone,email,office_address,
                    description,create_time,update_time)
                VALUES(:project,:name,:job,:department,:phone,:email,:address,:description,:now,:now)
                """, project, data, now).update(key, "id");
        return key.getKey().longValue();
    }

    void update(long project, long id, ContactWrite data, LocalDateTime now) {
        IntegrationChecks.updated(fields("""
                UPDATE t_integration_contact SET name=:name,job_title=:job,department_name=:department,phone=:phone,
                    email=:email,office_address=:address,description=:description,update_time=:now,version=version+1
                WHERE project_id=:project AND id=:id AND version=:version
                """, project, data, now).param("id", id).param("version", data.version()).update());
    }

    private JdbcClient.StatementSpec fields(String sql, long project, ContactWrite data, LocalDateTime now) {
        return jdbc.sql(sql).param("project", project).param("name", data.name().strip())
                .param("job", IntegrationChecks.optional(data.jobTitle()))
                .param("department", IntegrationChecks.optional(data.departmentName()))
                .param("phone", IntegrationChecks.optional(data.phone())).param("email", IntegrationChecks.optional(data.email()))
                .param("address", IntegrationChecks.optional(data.officeAddress()))
                .param("description", IntegrationChecks.optional(data.description())).param("now", now);
    }

    void delete(long project, long id, long version) {
        IntegrationChecks.updated(jdbc.sql("DELETE FROM t_integration_contact WHERE project_id=:project AND id=:id AND version=:version")
                .param("project", project).param("id", id).param("version", version).update());
    }
}
