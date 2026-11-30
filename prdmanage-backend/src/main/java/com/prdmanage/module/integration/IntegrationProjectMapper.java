package com.prdmanage.module.integration;

import static com.prdmanage.module.integration.IntegrationTypes.*;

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
class IntegrationProjectMapper {
    private static final String FROM = """
            FROM t_integration_project p
            LEFT JOIN t_dictionary_item c ON c.id=p.customer_type_item_id
            LEFT JOIN t_user manager ON manager.id=p.manager_id
            """;
    private static final String SELECT = """
            SELECT p.*, c.label AS customer_type_label, manager.display_name AS manager_name,
                   p.archived_at IS NOT NULL AS archived
            """;
    private final JdbcClient jdbc;

    IntegrationProjectMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    IntegrationQuery selection(CurrentUser actor, ObjectAccessService access, ProjectFilter filter) {
        var query = new IntegrationQuery();
        query.scope(access.scope(actor, TargetType.INTEGRATION_PROJECT, "p"), "project_");
        query.where(filter.archive() == Archive.ARCHIVED ? "p.archived_at IS NOT NULL" : "p.archived_at IS NULL");
        if (IntegrationChecks.optional(filter.q()) != null) {
            query.where("""
                    (p.name LIKE :q ESCAPE '!' OR p.project_no LIKE :q ESCAPE '!' OR p.oa_customer_names LIKE :q ESCAPE '!')
                    """, "q", IntegrationQuery.like(filter.q()));
        }
        if (filter.status() != null) query.where("p.status=:status", "status", filter.status().name());
        if (filter.projectType() != null) query.where("p.project_type=:type", "type", filter.projectType().name());
        if (IntegrationChecks.optional(filter.partnerName()) != null) {
            query.where("p.partner_name LIKE :partner ESCAPE '!'", "partner", IntegrationQuery.like(filter.partnerName()));
        }
        if (IntegrationChecks.optional(filter.province()) != null) query.where("p.province=:province", "province", filter.province().strip());
        if (IntegrationChecks.optional(filter.city()) != null) query.where("p.city=:city", "city", filter.city().strip());
        return query;
    }

    List<Project> list(IntegrationQuery query, String sort, long offset, int limit) {
        String order = IntegrationQuery.sort(sort, Map.of("name","p.name","projectNo","p.project_no",
                "updateTime","p.update_time","acceptedOn","p.accepted_on","status","p.status"), "p");
        return query.bind(jdbc, SELECT + FROM + query.where() + " ORDER BY " + order + " LIMIT :limit OFFSET :offset")
                .param("limit", limit).param("offset", offset).query(Project.class).list();
    }

    int count(IntegrationQuery query) {
        return query.bind(jdbc, "SELECT COUNT(*) FROM t_integration_project p" + query.where()).query(Integer.class).single();
    }

    Optional<Project> find(long id) {
        return jdbc.sql(SELECT + FROM + " WHERE p.id=:id").param("id", id).query(Project.class).optional();
    }

    Optional<ProjectState> state(long id, String lock) {
        return jdbc.sql("""
                SELECT id,name,oa_customer_names,project_no,manager_id,customer_type_item_id,
                     project_type,partner_name,province,city,status,accepted_on,version,
                     archived_at IS NOT NULL AS archived FROM t_integration_project WHERE id=:id
                """ + lock).param("id", id).query(ProjectState.class).optional();
    }

    long create(String number, ProjectWrite data, LocalDateTime now) {
        var key = new GeneratedKeyHolder();
        fields("""
                INSERT INTO t_integration_project(project_no,name,oa_customer_names,customer_type_item_id,project_type,partner_name,
                    province,city,address,longitude,latitude,manager_id,status,description,create_time,update_time)
                VALUES(:number,:name,:oaCustomerNames,:customer,:type,:partner,:province,:city,:address,:longitude,:latitude,
                    :manager,'NOT_STARTED',:description,:now,:now)
                """, data, now).param("number", number).update(key, "id");
        return key.getKey().longValue();
    }

    void update(long id, ProjectWrite data, LocalDateTime now) {
        IntegrationChecks.updated(fields("""
                UPDATE t_integration_project SET name=:name,oa_customer_names=:oaCustomerNames,customer_type_item_id=:customer,
                    project_type=:type,partner_name=:partner,province=:province,city=:city,address=:address,
                    longitude=:longitude,latitude=:latitude,manager_id=:manager,description=:description,
                    update_time=:now,version=version+1 WHERE id=:id AND version=:version
                """, data, now).param("id", id).param("version", data.version()).update());
    }

    private JdbcClient.StatementSpec fields(String sql, ProjectWrite data, LocalDateTime now) {
        return jdbc.sql(sql).param("name", data.name()).param("oaCustomerNames", data.oaCustomerNames())
                .param("customer", data.customerTypeItemId())
                .param("type", data.projectType().name()).param("partner", IntegrationChecks.optional(data.partnerName()))
                .param("province", IntegrationChecks.optional(data.province())).param("city", IntegrationChecks.optional(data.city()))
                .param("address", IntegrationChecks.optional(data.address())).param("longitude", data.longitude())
                .param("latitude", data.latitude()).param("manager", data.managerId())
                .param("description", IntegrationChecks.optional(data.description())).param("now", now);
    }

    void status(ProjectState project, ProjectStatus status, LocalDate accepted, LocalDateTime now) {
        IntegrationChecks.updated(jdbc.sql("""
                UPDATE t_integration_project SET status=:status,accepted_on=:accepted,update_time=:now,
                    version=version+1 WHERE id=:id AND version=:version
                """).param("status", status.name()).param("accepted", accepted).param("now", now)
                .param("id", project.id()).param("version", project.version()).update());
    }

    void archive(ProjectState project, Long actor, LocalDateTime now) {
        IntegrationChecks.updated(jdbc.sql("""
                UPDATE t_integration_project SET archived_at=:archived,archived_by=:actor,update_time=:now,version=version+1
                WHERE id=:id AND version=:version
                """).param("archived", actor == null ? null : now).param("actor", actor).param("now", now)
                .param("id", project.id()).param("version", project.version()).update());
    }

    void delete(ProjectState project) {
        IntegrationChecks.updated(jdbc.sql("DELETE FROM t_integration_project WHERE id=:id AND version=:version")
                .param("id", project.id()).param("version", project.version()).update());
    }

    boolean unfinishedTasks(long id) {
        return jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM t_integration_task
                    WHERE project_id=:id AND status IN ('NOT_STARTED','IN_PROGRESS'))
                """).param("id", id).query(Boolean.class).single();
    }

    boolean hasRecords(long id) {
        return jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM t_integration_contact WHERE project_id=:id)
                    OR EXISTS(SELECT 1 FROM t_installed_device WHERE project_id=:id)
                    OR EXISTS(SELECT 1 FROM t_integration_task WHERE project_id=:id)
                    OR EXISTS(SELECT 1 FROM t_issue WHERE integration_project_id=:id)
                    OR EXISTS(SELECT 1 FROM t_presales_support WHERE integration_project_id=:id)
                """).param("id", id).query(Boolean.class).single();
    }

    List<IssueLink> issues(IntegrationQuery query, long offset, int limit) {
        String sql = """
                SELECT i.id,i.issue_no,i.title,i.type,i.status,i.update_time FROM t_issue i
                """ + query.where() + " ORDER BY i.update_time DESC,i.id DESC LIMIT :limit OFFSET :offset";
        return query.bind(jdbc, sql).param("limit", limit).param("offset", offset).query(IssueLink.class).list();
    }

    int issueCount(IntegrationQuery query) {
        return query.bind(jdbc, "SELECT COUNT(*) FROM t_issue i" + query.where()).query(Integer.class).single();
    }

    record ProjectState(long id, String name, String oaCustomerNames, String projectNo, Long managerId, long customerTypeItemId,
                        ProjectType projectType, String partnerName, String province, String city,
                        ProjectStatus status, LocalDate acceptedOn, long version, boolean archived) {}
}
