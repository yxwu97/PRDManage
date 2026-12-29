package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.issue.IssueObjectLinks.Links;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class IssueMapper {
    private static final Pattern ISSUE_NUMBER_KEY = Pattern.compile("for key '(?:[^']+\\.)?uq_issue_no'$");
    private static final String WORK_ORDER = """
            i.custom_integration_type,i.oa_task_type,i.code_or_structure_change,i.operations_self_handling,
            i.required_completion_date,i.expected_completion_date
            """;
    private static final String UPDATE_FIELDS = """
            UPDATE t_issue SET title=:title,type=:type,priority_item_id=:priority,importance_item_id=:importance,
                urgency_item_id=:urgency,module_item_id=:module,rd_project_id=:project,problem_html=:problem,
                integration_project_id=:integration,product_id=:product,device_model_id=:model,
                software_product_id=:software,customer_id=:customer,issue_no=:number,proposed_by=:proposer,
                proposed_on=:proposedOn,solution_html=:solution,custom_integration_type=:customType,
                oa_task_type=:taskType,code_or_structure_change=:codeChange,operations_self_handling=:selfHandling,
                required_completion_date=:requiredDate,expected_completion_date=:expectedDate,
                reproduction_steps=:steps,description=:description,
            """;
    private static final String UPDATE_LIFECYCLE = """
            status=:status,actual_completion_date=:actualDate,assigned_by=:assigner,assigned_at=:assignedAt,
            resolved_by=:resolver,resolved_on=:resolvedOn,resolved_at=:resolvedAt,closed_by=:closer,closed_on=:closedOn,
            """;
    private static final String UPDATE_VERSION = """
            update_time=:now,version=version+1 WHERE id=:id AND version=:version
            """;
    private static final String SUMMARY = """
            SELECT i.id,i.issue_no,i.title,i.type,i.status,i.priority_item_id,priority.label AS priority_label,
                i.importance_item_id,importance.label AS importance_label,i.urgency_item_id,urgency.label AS urgency_label,
                i.module_item_id,module.label AS module_label,module.item_code AS module_item_code,
                project.id AS rd_project_id,project.project_no AS rd_project_no,project.name AS rd_project_name,
                integration.id AS integration_project_id,integration.name AS integration_project_name,
                product.id AS product_id,product.name AS product_name,
                model.id AS device_model_id,model.name AS device_model_name,
                software.id AS software_product_id,software.name AS software_product_name,
                i.proposed_by,proposer.display_name AS proposer_name,i.proposed_on,
                i.required_completion_date,i.expected_completion_date,i.actual_completion_date,i.closed_on,
                (SELECT GROUP_CONCAT(u.display_name ORDER BY p.user_id SEPARATOR '、')
                   FROM t_issue_participant p JOIN t_user u ON u.id=p.user_id
                  WHERE p.issue_id=i.id AND p.role='OWNER') AS owner_names,
                i.update_time,i.version,NULL AS owners,
                EXISTS(SELECT 1 FROM t_issue_oa_source src WHERE src.issue_id=i.id) AS has_oa_source
            FROM t_issue i
            LEFT JOIN t_dictionary_item priority ON priority.id=i.priority_item_id
            LEFT JOIN t_dictionary_item importance ON importance.id=i.importance_item_id
            LEFT JOIN t_dictionary_item urgency ON urgency.id=i.urgency_item_id
            LEFT JOIN t_dictionary_item module ON module.id=i.module_item_id
            JOIN t_user proposer ON proposer.id=i.proposed_by
            """;
    static final String HAS_OA_SOURCE = "EXISTS(SELECT 1 FROM t_issue_oa_source src WHERE src.issue_id=t_issue.id)";
    private static final String HISTORICAL_ELIGIBILITY =
            "proposed_on <= :cutoffDate AND status IN ('UNASSIGNED','IN_PROGRESS','RESOLVED')"
            + " AND NOT " + HAS_OA_SOURCE;
    private static final String HISTORICAL_FIELDS = """
            id, issue_no, title, status, proposed_on, actual_completion_date,
            expected_completion_date, required_completion_date, version,
            COALESCE(actual_completion_date, expected_completion_date, required_completion_date, proposed_on)
                AS target_actual_completion_date
            """;

    private final JdbcClient jdbc;
    private final ObjectAccessService access;

    IssueMapper(JdbcClient jdbc, ObjectAccessService access) {
        this.jdbc = jdbc;
        this.access = access;
    }

    void requireOperationsSource(long id) {
        // Only BSCM04 is imported into t_issue_oa_source, including already reviewed records.
        if (!jdbc.sql("SELECT EXISTS(SELECT 1 FROM t_issue_oa_source WHERE issue_id=?)")
                .param(id).query(Boolean.class).single()) {
            throw IssueChecks.notFound();
        }
    }

    List<Summary> list(CurrentUser actor, IssueFilter.Query query, String sort, long offset, int size) {
        return scoped(actor, SUMMARY, query, " ORDER BY " + sort + " LIMIT :limit OFFSET :offset")
                .param("offset", offset).param("limit", size).query(Summary.class).list();
    }

    int count(CurrentUser actor, IssueFilter.Query query) {
        return scoped(actor, "SELECT COUNT(*) FROM t_issue i", query, "").query(Integer.class).single();
    }

    Optional<Summary> summary(CurrentUser actor, long id) {
        return scoped(actor, SUMMARY, new IssueFilter.Query(" WHERE i.id=:id", java.util.Map.of("id", id)), "")
                .query(Summary.class).optional();
    }

    private JdbcClient.StatementSpec scoped(CurrentUser actor, String select, IssueFilter.Query query, String suffix) {
        var parameters = new HashMap<>(query.params());
        String joins = IssueObjectLinks.visibleJoins(access, actor, parameters);
        return jdbc.sql(select + joins + query.where() + suffix).params(parameters);
    }

    Optional<Stored> read(long id, boolean lock) {
        return jdbc.sql("""
                SELECT i.id,issue_no,title,type,status,customer_id,priority_item_id,importance_item_id,urgency_item_id,module_item_id,
                    rd_project_id,integration_project_id,product_id,device_model_id,software_product_id,
                    proposed_by,proposed_on,assigned_by,assigned_at,resolved_by,resolved_on,resolved_at,closed_by,closed_on,
                    problem_html,solution_html,reproduction_steps,description,version,actual_completion_date,
                """ + WORK_ORDER + ",EXISTS(SELECT 1 FROM t_issue_oa_source src WHERE src.issue_id=i.id) AS has_oa_source"
                + " FROM t_issue i WHERE i.id=:id" + (lock ? " FOR UPDATE" : ""))
                .param("id", id).query(Stored.class).optional();
    }

    Long issueIdByNumber(String number) {
        return jdbc.sql("SELECT id FROM t_issue WHERE issue_no=:number").param("number", number)
                .query(Long.class).optional().orElse(null);
    }

    static boolean issueNumberConflict(DuplicateKeyException failure) {
        for (Throwable cause = failure.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getErrorCode() == 1062 && sql.getMessage() != null
                    && ISSUE_NUMBER_KEY.matcher(sql.getMessage()).find()) return true;
        }
        return false;
    }

    Extra extra(long id) {
        return jdbc.sql("""
                SELECT i.problem_html,i.solution_html,i.reproduction_steps,i.description,
                    i.assigned_by,a.display_name AS assigner_name,i.assigned_at,
                    i.resolved_by,r.display_name AS resolver_name,i.resolved_on,i.resolved_at,
                    i.closed_by,c.display_name AS closer_name,
                """ + WORK_ORDER + """
                FROM t_issue i LEFT JOIN t_user a ON a.id=i.assigned_by
                    LEFT JOIN t_user r ON r.id=i.resolved_by LEFT JOIN t_user c ON c.id=i.closed_by
                WHERE i.id=:id
                """).param("id", id).query(Extra.class).single();
    }

    List<HistoricalCandidate> historicalCandidates(LocalDate cutoffDate, long offset, int size) {
        return jdbc.sql("SELECT " + HISTORICAL_FIELDS + " FROM t_issue WHERE " + HISTORICAL_ELIGIBILITY
                        + " ORDER BY id LIMIT :limit OFFSET :offset")
                .param("cutoffDate", cutoffDate).param("limit", size).param("offset", offset)
                .query(HistoricalCandidate.class).list();
    }

    int countHistoricalCandidates(LocalDate cutoffDate) {
        return jdbc.sql("SELECT COUNT(*) FROM t_issue WHERE " + HISTORICAL_ELIGIBILITY)
                .param("cutoffDate", cutoffDate).query(Integer.class).single();
    }

    List<HistoricalRow> lockHistorical(LocalDate cutoffDate) {
        return historicalLock(HISTORICAL_ELIGIBILITY).param("cutoffDate", cutoffDate)
                .query(HistoricalRow.class).list();
    }

    List<HistoricalRow> lockHistorical(Collection<Long> ids) {
        return historicalLock("id IN (:ids)").param("ids", ids).query(HistoricalRow.class).list();
    }

    private JdbcClient.StatementSpec historicalLock(String predicate) {
        return jdbc.sql("SELECT " + HISTORICAL_FIELDS + ", description, " + HAS_OA_SOURCE
                + " AS has_oa_source FROM t_issue FORCE INDEX (PRIMARY) WHERE "
                + predicate + " ORDER BY id FOR UPDATE");
    }

    String historicalActorName(long actorId) {
        return jdbc.sql("SELECT display_name FROM t_user WHERE id=:id")
                .param("id", actorId).query(String.class).single();
    }

    void updateHistoricalClose(HistoricalRow before, String description, long actor, LocalDate closedOn,
                               LocalDateTime now) {
        int updated = jdbc.sql("""
                UPDATE t_issue SET status='CLOSED', actual_completion_date=:actualDate,
                    closed_by=:actor, closed_on=:closedOn, description=:description,
                """ + UPDATE_VERSION)
                .param("actualDate", before.targetActualCompletionDate()).param("actor", actor)
                .param("closedOn", closedOn).param("description", description).param("now", now)
                .param("id", before.id()).param("version", before.version()).update();
        if (updated != 1) throw IssueChecks.versionConflict();
    }

    record HistoricalRow(long id, String issueNo, Status status, LocalDate proposedOn, LocalDate actualCompletionDate,
                         LocalDate targetActualCompletionDate, String description, long version, boolean hasOaSource) {
    }

    long insert(OaIdentity identity, Values values, Long customer, OaIssueLifecycle lifecycle, LocalDateTime now) {
        var key = new GeneratedKeyHolder();
        var sql = fields(jdbc.sql("""
                INSERT INTO t_issue(issue_no,title,type,status,priority_item_id,importance_item_id,urgency_item_id,
                    module_item_id,rd_project_id,integration_project_id,product_id,device_model_id,software_product_id,
                    customer_id,proposed_by,proposed_on,problem_html,reproduction_steps,description,solution_html,
                    custom_integration_type,oa_task_type,code_or_structure_change,operations_self_handling,required_completion_date,
                    expected_completion_date,actual_completion_date,resolved_on,closed_on,create_time,update_time)
                VALUES(:number,:title,:type,:status,:priority,:importance,:urgency,:module,:project,
                    :integration,:product,:model,:software,:customer,:proposer,
                    :proposedOn,:problem,:steps,:description,:solution,
                    :customType,:taskType,:codeChange,:selfHandling,:requiredDate,:expectedDate,:actualDate,:resolvedOn,
                    :closedOn,:now,:now)
                """), values, identity).param("customer", customer).param("now", now);
        oaLifecycle(sql, lifecycle).update(key, "id");
        return key.getKey().longValue();
    }

    void update(Stored before, Values values, IssueLifecycleEdits edits, LocalDateTime now) {
        var sql = fields(jdbc.sql(UPDATE_FIELDS + UPDATE_LIFECYCLE + UPDATE_VERSION), values, before.identity())
                .param("customer", before.customerId());
        updateVersion(lifecycle(sql, edits), before, now);
    }

    void updateLifecycle(Stored before, IssueLifecycleEdits edits, LocalDateTime now) {
        var sql = jdbc.sql("UPDATE t_issue SET " + UPDATE_LIFECYCLE + UPDATE_VERSION);
        updateVersion(lifecycle(sql, edits), before, now);
    }

    void updatePriority(Stored before, Long priority, LocalDateTime now) {
        var sql = jdbc.sql("UPDATE t_issue SET priority_item_id=:priority," + UPDATE_VERSION)
                .param("priority", priority);
        updateVersion(sql, before, now);
    }

    private static JdbcClient.StatementSpec lifecycle(JdbcClient.StatementSpec sql, IssueLifecycleEdits edits) {
        return sql.param("status", edits.status().name()).param("actualDate", edits.actualCompletionDate())
                .param("assigner", edits.assignment().by()).param("assignedAt", edits.assignment().at())
                .param("resolver", edits.resolution().by()).param("resolvedOn", edits.resolution().on())
                .param("resolvedAt", edits.resolution().at()).param("closer", edits.closure().by())
                .param("closedOn", edits.closure().on());
    }

    void update(Stored before, Values values, OaIdentity identity, Long customer,
                OaIssueLifecycle lifecycle, LocalDateTime now) {
        var sql = fields(jdbc.sql(UPDATE_FIELDS + """
                status=:status,actual_completion_date=:actualDate,resolved_on=:resolvedOn,closed_on=:closedOn,
                """ + UPDATE_VERSION), values, identity).param("customer", customer);
        updateVersion(oaLifecycle(sql, lifecycle), before, now);
    }

    private static JdbcClient.StatementSpec oaLifecycle(JdbcClient.StatementSpec sql, OaIssueLifecycle lifecycle) {
        return sql.param("status", lifecycle.status().name()).param("actualDate", lifecycle.actualCompletionDate())
                .param("resolvedOn", lifecycle.resolvedOn()).param("closedOn", lifecycle.closedOn());
    }

    private static void updateVersion(JdbcClient.StatementSpec sql, Stored before, LocalDateTime now) {
        int updated = sql.param("now", now).param("id", before.id()).param("version", before.version()).update();
        if (updated != 1) {
            throw IssueChecks.versionConflict();
        }
    }

    void updateFrozen(Stored before, String number, LocalDate expectedCompletionDate,
                      OaIssueLifecycle lifecycle, String description, LocalDateTime now) {
        boolean changedDate = !Objects.equals(before.expectedCompletionDate(), expectedCompletionDate);
        String expectedField = changedDate ? "expected_completion_date=:expectedDate," : "";
        var sql = jdbc.sql("""
                UPDATE t_issue SET issue_no=:number,status=:status,actual_completion_date=:actualDate,
                    resolved_on=:resolvedOn,closed_on=:closedOn,description=:description,
                """ + expectedField + UPDATE_VERSION).param("number", number).param("description", description);
        if (changedDate) sql.param("expectedDate", expectedCompletionDate);
        updateVersion(oaLifecycle(sql, lifecycle), before, now);
    }

    void move(Stored before, Status target, TransitionRequest request, String solution, long actor,
              LocalDate date, LocalDateTime now) {
        String changes = switch (request.action()) {
            case ASSIGN -> ",assigned_by=:actor,assigned_at=:now";
            case RESOLVE -> ",solution_html=:solution,resolved_by=:actor,resolved_on=:date,resolved_at=:now";
            case RETURN -> ",resolved_by=NULL,resolved_on=NULL,resolved_at=NULL,actual_completion_date=NULL";
            case CLOSE -> ",closed_by=:actor,closed_on=:date";
        };
        int updated = jdbc.sql("UPDATE t_issue SET status=:status,update_time=:now,version=version+1" + changes
                        + " WHERE id=:id AND version=:version")
                .param("status", target.name()).param("now", now).param("actor", actor).param("date", date)
                .param("solution", solution).param("id", before.id()).param("version", before.version()).update();
        if (updated != 1) {
            throw IssueChecks.versionConflict();
        }
    }

    private static JdbcClient.StatementSpec fields(JdbcClient.StatementSpec sql, Values values, OaIdentity identity) {
        var order = values.workOrderFields();
        return sql.param("number", identity.issueNo()).param("proposer", identity.proposedBy())
                .param("proposedOn", identity.proposedOn()).param("title", values.title()).param("type", values.type().name())
                .param("priority", values.priorityItemId()).param("importance", values.importanceItemId())
                .param("urgency", values.urgencyItemId()).param("module", values.moduleItemId())
                .param("project", values.rdProjectId()).param("integration", values.links().integrationProjectId())
                .param("product", values.links().productId()).param("model", values.links().deviceModelId())
                .param("software", values.links().softwareProductId()).param("problem", values.problemHtml())
                .param("steps", values.reproductionSteps()).param("description", values.description())
                .param("solution", values.solutionHtml()).param("customType", order.customIntegrationType())
                .param("taskType", order.oaTaskType()).param("codeChange", order.codeOrStructureChange())
                .param("selfHandling", order.operationsSelfHandling()).param("requiredDate", order.requiredCompletionDate())
                .param("expectedDate", order.expectedCompletionDate());
    }

    record Stored(long id, String issueNo, String title, Type type, Status status, Long customerId, Long priorityItemId, Long importanceItemId,
                  Long urgencyItemId, Long moduleItemId, Long rdProjectId, Long integrationProjectId,
                  Long productId, Long deviceModelId, Long softwareProductId, long proposedBy, LocalDate proposedOn,
                  Long assignedBy, LocalDateTime assignedAt, Long resolvedBy, LocalDate resolvedOn, LocalDateTime resolvedAt,
                  Long closedBy, LocalDate closedOn, String problemHtml, String solutionHtml, String reproductionSteps, String description,
                  String customIntegrationType, String oaTaskType, String codeOrStructureChange, String operationsSelfHandling,
                  LocalDate requiredCompletionDate, LocalDate expectedCompletionDate, LocalDate actualCompletionDate,
                  boolean hasOaSource, long version) {
        WorkOrderFields workOrderFields() {
            return new WorkOrderFields(customIntegrationType, oaTaskType, codeOrStructureChange, operationsSelfHandling,
                    requiredCompletionDate, expectedCompletionDate);
        }
        OaIdentity identity() {
            return new OaIdentity(issueNo, proposedBy, proposedOn);
        }
    }

    record Values(String title, Type type, Long priorityItemId, Long importanceItemId, Long urgencyItemId,
                  Long moduleItemId, Long rdProjectId, Links links, String problemHtml,
                  String reproductionSteps, String description, String solutionHtml, WorkOrderFields workOrderFields) {
    }

    record Extra(String problemHtml, String solutionHtml, String reproductionSteps, String description,
                 Long assignedBy, String assignerName, LocalDateTime assignedAt,
                 Long resolvedBy, String resolverName, LocalDate resolvedOn, LocalDateTime resolvedAt,
                 Long closedBy, String closerName,
                 String customIntegrationType, String oaTaskType,
                 String codeOrStructureChange, String operationsSelfHandling, LocalDate requiredCompletionDate,
                 LocalDate expectedCompletionDate) {
        WorkOrderFields workOrderFields() {
            return new WorkOrderFields(customIntegrationType, oaTaskType, codeOrStructureChange, operationsSelfHandling,
                    requiredCompletionDate, expectedCompletionDate);
        }
    }
}
