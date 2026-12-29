package com.prdmanage.module.presales;

import static com.prdmanage.module.presales.PresalesTypes.Status;
import static com.prdmanage.module.presales.PresalesTypes.Summary;
import static com.prdmanage.module.presales.PresalesTypes.HistoricalCandidate;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.issue.IssueObjectLinks;
import com.prdmanage.module.issue.IssueObjectLinks.Links;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class PresalesMapper {
    static final String TABLE = "t_presales_support";
    private static final Pattern SUPPORT_NUMBER_KEY = Pattern.compile("for key '(?:[^']+\\.)?uq_presales_support_no'$");
    private static final String SUMMARY = """
            SELECT s.id,s.workflow_type,s.support_no,s.title,s.status,
                s.importance_item_id,importance.label AS importance_label,s.urgency_item_id,urgency.label AS urgency_label,
                project.id AS rd_project_id,project.project_no AS rd_project_no,project.name AS rd_project_name,
                integration.id AS integration_project_id,integration.name AS integration_project_name,
                product.id AS product_id,product.name AS product_name,
                model.id AS device_model_id,model.name AS device_model_name,
                software.id AS software_product_id,software.name AS software_product_name,
                IF(s.proposer_missing,NULL,s.proposed_by) AS proposed_by,
                IF(s.proposer_missing,'来源未提供',proposer.display_name) AS proposer_name,s.proposed_on,s.required_completion_date,
                IF(s.workflow_type IN ('SER01','SER02') AND src.support_id IS NULL,NULL,s.expected_completion_date)
                    AS expected_completion_date,s.actual_completion_date,(SELECT GROUP_CONCAT(u.display_name ORDER BY p.user_id SEPARATOR '、')
                    FROM t_presales_support_participant p JOIN t_user u ON u.id=p.user_id
                    WHERE p.support_id=s.id AND p.role='OWNER') AS owner_names,s.update_time,s.version,
                src.support_id IS NOT NULL AS has_oa_source,NULL AS owners
            FROM t_presales_support s
            LEFT JOIN t_presales_oa_source src ON src.support_id=s.id
            LEFT JOIN t_dictionary_item importance ON importance.id=s.importance_item_id
            LEFT JOIN t_dictionary_item urgency ON urgency.id=s.urgency_item_id
            JOIN t_user proposer ON proposer.id=s.proposed_by
            """;
    private static final String FIELDS = """
            support_no=:number,title=:title,importance_item_id=:importance,urgency_item_id=:urgency,
            rd_project_id=:project,integration_project_id=:integration,product_id=:product,device_model_id=:model,
            software_product_id=:software,customer_id=:customer,proposed_by=:proposer,proposed_on=:proposedOn,
            requirement_html=:requirement,solution_html=:solution,report_html=:report,description=:description,
            required_completion_date=:requiredDate,expected_completion_date=:expectedDate,
            """;
    private static final String LIFECYCLE = """
            status=:status,actual_completion_date=:actualDate,
            assigned_by=:assigner,assigned_on=:assignedOn,assigned_at=:assignedAt,
            resolved_by=:resolver,resolved_on=:resolvedOn,resolved_at=:resolvedAt,closed_by=:closer,closed_on=:closedOn,
            """;
    private static final String BUMP = "update_time=:now,version=version+1 WHERE id=:id AND version=:version";
    private static final String HISTORY_COLUMNS = """
            id,support_no,status,proposed_on,actual_completion_date,NULL AS expected_completion_date,required_completion_date,version
            """;
    private static final String HAS_SOURCE = "EXISTS (SELECT 1 FROM t_presales_oa_source src WHERE src.support_id=t_presales_support.id)";
    private static final String HISTORY_CONDITION =
            " WHERE workflow_type='SER01' AND proposed_on<=:cutoffDate AND status IN ('UNASSIGNED','IN_PROGRESS','RESOLVED')"
                    + " AND NOT " + HAS_SOURCE;
    private final JdbcClient jdbc;
    private final ObjectAccessService access;

    PresalesMapper(JdbcClient jdbc, ObjectAccessService access) {
        this.jdbc = jdbc;
        this.access = access;
    }

    List<Summary> list(CurrentUser actor, PresalesFilter.Query query, String order, long offset, int limit) {
        return scoped(actor, SUMMARY, query, " ORDER BY " + order + " LIMIT :limit OFFSET :offset")
                .param("offset", offset).param("limit", limit).query(Summary.class).list();
    }

    int count(CurrentUser actor, PresalesFilter.Query query) {
        return scoped(actor, "SELECT COUNT(*) FROM t_presales_support s", query, "").query(Integer.class).single();
    }

    Summary summary(CurrentUser actor, long id) {
        return scoped(actor, SUMMARY, new PresalesFilter.Query(" WHERE s.id=:id", Map.of("id", id)), "")
                .query(Summary.class).optional().orElseThrow(PresalesRules::notFound);
    }

    private JdbcClient.StatementSpec scoped(CurrentUser actor, String select, PresalesFilter.Query query, String suffix) {
        var parameters = new HashMap<>(query.params());
        var joins = IssueObjectLinks.visibleJoins(access, actor, parameters, "s");
        return jdbc.sql(select + joins + query.where() + suffix).params(parameters);
    }

    void requireManual(long id) {
        com.prdmanage.module.access.OaSourcePolicy.requireSupportWritable(jdbc, id);
    }

    String workflowType(long id) {
        return jdbc.sql("SELECT workflow_type FROM t_presales_support WHERE id=?")
                .param(id).query(String.class).optional().orElseThrow(PresalesRules::notFound);
    }

    void requireWorkflow(long id, PresalesTypes.Workflow workflow) {
        if (!workflow.name().equals(workflowType(id))) throw PresalesRules.notFound();
    }

    void confirmProposer(long id) {
        jdbc.sql("UPDATE t_presales_support SET proposer_missing=FALSE WHERE id=? AND proposer_missing")
                .param(id).update();
    }

    Optional<Stored> read(long id, boolean lock) {
        return jdbc.sql("SELECT * FROM t_presales_support WHERE id=:id" + (lock ? " FOR UPDATE" : ""))
                .param("id", id).query(Stored.class).optional();
    }

    List<HistoricalCandidate> historicalCandidates(LocalDate cutoff, long offset, int limit) {
        return jdbc.sql("SELECT " + HISTORY_COLUMNS + """
                ,title,
                COALESCE(actual_completion_date,required_completion_date,proposed_on)
                    AS target_actual_completion_date
                FROM t_presales_support
                """ + HISTORY_CONDITION + " ORDER BY id LIMIT :limit OFFSET :offset")
                .param("cutoffDate", cutoff).param("offset", offset).param("limit", limit)
                .query(HistoricalCandidate.class).list();
    }

    int countHistoricalCandidates(LocalDate cutoff) {
        return jdbc.sql("SELECT COUNT(*) FROM t_presales_support" + HISTORY_CONDITION)
                .param("cutoffDate", cutoff).query(Integer.class).single();
    }

    List<HistoricalRow> lockHistoricalCandidates(LocalDate cutoff) {
        return jdbc.sql("SELECT " + HISTORY_COLUMNS + ",description FROM t_presales_support FORCE INDEX (PRIMARY)"
                + HISTORY_CONDITION + " ORDER BY id FOR UPDATE")
                .param("cutoffDate", cutoff).query(HistoricalRow.class).list();
    }

    Optional<HistoricalRow> lockHistoricalCandidate(long id) {
        return jdbc.sql("SELECT " + HISTORY_COLUMNS + ",description FROM t_presales_support WHERE id=:id "
                + "AND (workflow_type='SER01' OR " + HAS_SOURCE + ") FOR UPDATE")
                .param("id", id).query(HistoricalRow.class).optional();
    }

    void requireManualRows(List<HistoricalRow> locked) {
        if (locked.isEmpty()) return;
        var ids = locked.stream().map(HistoricalRow::id).toList();
        for (int start = 0; start < ids.size(); start += 1000) {
            boolean linked = jdbc.sql("SELECT EXISTS(SELECT 1 FROM t_presales_oa_source WHERE support_id IN (:ids))")
                    .param("ids", ids.subList(start, Math.min(start + 1000, ids.size()))).query(Boolean.class).single();
            com.prdmanage.module.access.OaSourcePolicy.requireManual(linked);
        }
    }

    String historicalActorName(long actorId) {
        return jdbc.sql("SELECT display_name FROM t_user WHERE id=:id").param("id", actorId).query(String.class).single();
    }

    void updateHistoricalClose(HistoricalRow before, LocalDate date, String description, long actor, LocalDate today,
                               LocalDateTime now) {
        int updated = jdbc.sql("""
                UPDATE t_presales_support SET status='CLOSED',actual_completion_date=:date,description=:description,
                    closed_by=:actor,closed_on=:today,
                """ + BUMP).param("date", date).param("description", description).param("actor", actor)
                .param("today", today).param("now", now).param("id", before.id()).param("version", before.version()).update();
        if (updated != 1) throw PresalesRules.versionConflict();
    }

    Long idByNumber(String number, PresalesTypes.Workflow workflow) {
        return jdbc.sql("SELECT id FROM t_presales_support WHERE workflow_type=:type AND support_no=:number").param("type", workflow.name()).param("number", number)
                .query(Long.class).optional().orElse(null);
    }

    Extra extra(long id) {
        return jdbc.sql("""
                SELECT a.display_name AS assigner_name,r.display_name AS resolver_name,c.display_name AS closer_name
                FROM t_presales_support s LEFT JOIN t_user a ON a.id=s.assigned_by
                    LEFT JOIN t_user r ON r.id=s.resolved_by LEFT JOIN t_user c ON c.id=s.closed_by
                WHERE s.id=:id
                """).param("id", id).query(Extra.class).single();
    }

    long insert(PresalesTypes.Workflow workflow, Values values, PresalesLifecycleEdits edits, LocalDateTime now) {
        var key = new GeneratedKeyHolder();
        var statement = jdbc.sql("INSERT INTO t_presales_support SET workflow_type=:workflow," + FIELDS + LIFECYCLE
                + "create_time=:now,update_time=:now");
        lifecycle(fields(statement, values), edits).param("workflow", workflow.name()).param("now", now).update(key, "id");
        return key.getKey().longValue();
    }

    void update(Stored before, Values values, PresalesLifecycleEdits edits, LocalDateTime now) {
        var statement = jdbc.sql("UPDATE t_presales_support SET " + FIELDS + LIFECYCLE + BUMP);
        updateVersion(lifecycle(fields(statement, values), edits), before, now);
    }

    void updateLifecycle(Stored before, PresalesLifecycleEdits edits, LocalDateTime now) {
        updateVersion(lifecycle(jdbc.sql("UPDATE t_presales_support SET " + LIFECYCLE + BUMP), edits), before, now);
    }

    private static JdbcClient.StatementSpec fields(JdbcClient.StatementSpec sql, Values values) {
        return sql.param("number", values.supportNo()).param("title", values.title())
                .param("importance", values.importanceItemId()).param("urgency", values.urgencyItemId())
                .param("project", values.rdProjectId()).param("integration", values.links().integrationProjectId())
                .param("product", values.links().productId()).param("model", values.links().deviceModelId())
                .param("software", values.links().softwareProductId()).param("customer", values.customerId())
                .param("proposer", values.proposedBy()).param("proposedOn", values.proposedOn())
                .param("requirement", values.requirementHtml()).param("solution", values.solutionHtml())
                .param("report", values.reportHtml()).param("description", values.description())
                .param("requiredDate", values.requiredCompletionDate()).param("expectedDate", values.expectedCompletionDate());
    }

    private static JdbcClient.StatementSpec lifecycle(JdbcClient.StatementSpec sql, PresalesLifecycleEdits edits) {
        return sql.param("status", edits.status().name()).param("actualDate", edits.actualCompletionDate())
                .param("assigner", edits.assignment().by()).param("assignedOn", edits.assignment().on())
                .param("assignedAt", edits.assignment().at()).param("resolver", edits.resolution().by())
                .param("resolvedOn", edits.resolution().on()).param("resolvedAt", edits.resolution().at())
                .param("closer", edits.closure().by()).param("closedOn", edits.closure().on());
    }

    private static void updateVersion(JdbcClient.StatementSpec sql, Stored before, LocalDateTime now) {
        int updated = sql.param("now", now).param("id", before.id()).param("version", before.version()).update();
        if (updated != 1) throw PresalesRules.versionConflict();
    }

    static boolean numberConflict(DuplicateKeyException failure) {
        for (Throwable cause = failure.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getErrorCode() == 1062 && sql.getMessage() != null
                    && SUPPORT_NUMBER_KEY.matcher(sql.getMessage()).find()) return true;
        }
        return false;
    }

    record Stored(long id, String supportNo, String title, Status status, Long importanceItemId,
                  Long urgencyItemId, Long rdProjectId, Long integrationProjectId, Long productId,
                  Long deviceModelId, Long softwareProductId, Long customerId, long proposedBy, LocalDate proposedOn,
                  String requirementHtml, String solutionHtml, String reportHtml, String description,
                  Long assignedBy, LocalDate assignedOn, LocalDateTime assignedAt, LocalDate requiredCompletionDate,
                  LocalDate expectedCompletionDate, LocalDate actualCompletionDate, Long resolvedBy,
                  LocalDate resolvedOn, LocalDateTime resolvedAt,
                  Long closedBy, LocalDate closedOn, LocalDateTime updateTime, long version) {
        Links links() {
            return new Links(integrationProjectId, productId, deviceModelId, softwareProductId);
        }

        Values values() {
            return new Values(supportNo, title, importanceItemId, urgencyItemId, rdProjectId, links(),
                    customerId, proposedBy, proposedOn, requirementHtml, solutionHtml, reportHtml, description,
                    requiredCompletionDate, expectedCompletionDate);
        }
    }

    record Values(String supportNo, String title, Long importanceItemId, Long urgencyItemId,
                  Long rdProjectId, Links links, Long customerId, long proposedBy, LocalDate proposedOn,
                  String requirementHtml, String solutionHtml, String reportHtml, String description,
                  LocalDate requiredCompletionDate, LocalDate expectedCompletionDate) {
        Values withRichResults(String solution, String report) {
            return new Values(supportNo, title, importanceItemId, urgencyItemId, rdProjectId, links,
                    customerId, proposedBy, proposedOn, requirementHtml, solution, report, description,
                    requiredCompletionDate, expectedCompletionDate);
        }
    }

    record Extra(String assignerName, String resolverName, String closerName) {}

    record HistoricalRow(long id, String supportNo, Status status, LocalDate proposedOn, LocalDate actualCompletionDate,
                         LocalDate expectedCompletionDate, LocalDate requiredCompletionDate, long version, String description) {}
}
