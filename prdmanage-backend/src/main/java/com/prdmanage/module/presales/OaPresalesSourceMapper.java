package com.prdmanage.module.presales;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.module.presales.PresalesMapper.Stored;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class OaPresalesSourceMapper implements PresalesSourceHook {
    private static final String READ = """
            SELECT support_id,content_hash,applied_values,mapping_values,pending_customer,pending_conflict,
                customer_confirmed,reviewed_hash,
                (SELECT proposer_missing FROM t_presales_support WHERE id=t_presales_oa_source.support_id) AS missing_proposer
            FROM t_presales_oa_source
            """;

    record Applied(String title, String requirementHtml, String solutionHtml, String reportHtml, Long customerId) {
        static final Applied EMPTY = new Applied(null, null, null, null, null);
    }

    record Mapping(Long proposedBy, LocalDate proposedOn, Long projectId,
                   List<Long> ownerIds, boolean ownersConfirmed, String reviewedValues, boolean historicalClosed,
                   LocalDate expectedDate, boolean missingApplicant, String expectedState) {
        static final Mapping EMPTY = new Mapping(null, null, null, List.of(), false, null, false, null, false, null);

        Mapping {
            ownerIds = ownerIds == null ? List.of() : List.copyOf(ownerIds);
        }

        LocalDate trustedDate() {
            return "VALUE".equals(expectedState) || "CARRIED".equals(expectedState) || "INVALID".equals(expectedState)
                    ? expectedDate : null;
        }

        Mapping withoutReview() {
            return new Mapping(proposedBy, proposedOn, projectId, ownerIds, ownersConfirmed, null, historicalClosed, expectedDate, missingApplicant, expectedState);
        }
    }

    record Source(long supportId, String hash, Applied applied, Mapping mapping, boolean pendingCustomer,
                  boolean pendingConflict, boolean customerConfirmed, String reviewedHash, boolean missingProposer) {
        boolean pending() { return pendingCustomer || pendingConflict; }
    }

    record View(String danh, JsonNode rawRows, String contentHash, LocalDateTime syncedAt, List<String> pendingReasons,
                Long customerId, String customerName, long version, String expectedState, LocalDate expectedDate) {}

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final BusinessClock clock;

    OaPresalesSourceMapper(JdbcClient jdbc, ObjectMapper json, BusinessClock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    Optional<Source> find(PresalesTypes.Workflow workflow, String danh, boolean lock) {
        return jdbc.sql(READ + " WHERE workflow_type=? AND danh=?" + (lock ? " FOR UPDATE" : "")).param(workflow.name()).param(danh).query(this::read).optional();
    }

    private Source read(ResultSet row, int number) throws SQLException {
        String rawMapping = row.getString("mapping_values");
        return new Source(row.getLong("support_id"), row.getString("content_hash"),
                parse(row.getString("applied_values"), Applied.class),
                rawMapping == null ? Mapping.EMPTY : parse(rawMapping, Mapping.class),
                row.getBoolean("pending_customer"), row.getBoolean("pending_conflict"),
                row.getBoolean("customer_confirmed"), row.getString("reviewed_hash"), row.getBoolean("missing_proposer"));
    }

    void save(boolean insert, long supportId, OaPresalesBatch.Item item, String hash,
              Applied applied, Mapping mapping, boolean pendingCustomer, boolean pendingConflict) {
        String statement = insert ? """
                INSERT INTO t_presales_oa_source (workflow_type,support_id,danh,raw_rows,synced_at,content_hash,applied_values,
                    mapping_values,pending_customer,pending_conflict)
                VALUES (:workflow,:id,:danh,:rows,:now,:hash,:applied,:mapping,:customer,:conflict)
                """ : """
                UPDATE t_presales_oa_source SET raw_rows=:rows,synced_at=:now,content_hash=:hash,
                    applied_values=:applied,mapping_values=:mapping,pending_customer=:customer,
                    pending_conflict=:conflict,reviewed_hash=NULL
                WHERE workflow_type=:workflow AND support_id=:id AND danh=:danh
                """;
        jdbc.sql(statement).param("workflow", item.workflow().name()).param("id", supportId).param("danh", item.danh()).param("rows", item.rows().toString())
                .param("now", clock.utcDateTime()).param("hash", hash).param("applied", json.valueToTree(applied).toString())
                .param("mapping", json.valueToTree(mapping).toString()).param("customer", pendingCustomer)
                .param("conflict", pendingConflict).update();
    }

    void publishDate(OaPresalesSyncApplier.PendingDate candidate) {
        var next = candidate.after();
        boolean changed = !java.util.Objects.equals(candidate.before().date(), next.date());
        // Other business fields may already have advanced the version in the per-item transaction.
        int rows = jdbc.sql("""
                UPDATE t_presales_support s JOIN t_presales_oa_source src ON src.support_id=s.id
                SET s.version=s.version+IF(s.version=:prior AND :changed,1,0),
                    s.update_time=IF(:changed AND :prior>=0,:now,s.update_time),
                    s.expected_completion_date=:day,
                    src.mapping_values=JSON_SET(src.mapping_values,'$.expectedState',:state,'$.expectedDate',:text)
                WHERE s.id=:id AND src.content_hash=:hash AND s.workflow_type IN ('SER01','SER02')
                """).param("prior", candidate.priorVersion()).param("changed", changed)
                .param("now", clock.utcDateTime()).param("day", next.date()).param("state", next.state())
                .param("text", next.date() == null ? null : next.date().toString())
                .param("id", candidate.id()).param("hash", candidate.hash()).update();
        if (rows < 1) throw PresalesRules.versionConflict();
    }

    void refreshSupplemental(long id, OaPresalesBatch.Item item) {
        jdbc.sql("UPDATE t_presales_oa_source SET raw_rows=CAST(? AS JSON) WHERE support_id=? AND raw_rows<>CAST(? AS JSON)")
                .params(item.rows().toString(), id, item.rows().toString()).update();
    }

    void applyExtras(long id, Stored before, OaPresalesMerge.Change change, Source source, boolean alreadyUpdated) {
        boolean missing = change.missingApplicant();
        if (before == null ? !missing : source.missingProposer() == missing) return;
        // A single OA transaction must not increment the version twice.
        String bump = alreadyUpdated ? "" : ", version=version+1, update_time=UTC_TIMESTAMP(3)";
        jdbc.sql("UPDATE t_presales_support SET proposer_missing=?" + bump + " WHERE id=?")
                .params(missing, id).update();
    }

    boolean flagManualDivergence(long supportId) {
        return jdbc.sql("""
                UPDATE t_presales_oa_source SET pending_conflict=TRUE,synced_at=?
                WHERE support_id=? AND NOT pending_conflict
                """).params(clock.utcDateTime(), supportId).update() == 1;
    }

    Optional<View> view(long id) {
        return jdbc.sql("""
                SELECT s.danh,s.raw_rows,s.content_hash,s.synced_at,s.pending_customer,s.pending_conflict,
                       p.version,p.customer_id,c.original_name,
                       CASE WHEN s.workflow_type IN ('SER01','SER02')
                      THEN COALESCE(NULLIF(s.mapping_values->>'$.expectedState','null'),'UNVERIFIED')
                    END AS expected_state,
                       CASE WHEN s.workflow_type IN ('SER01','SER02')
                      AND s.mapping_values->>'$.expectedState' IN ('VALUE','CARRIED','INVALID')
                      THEN p.expected_completion_date
                    END AS expected_date
                FROM t_presales_oa_source s JOIN t_presales_support p ON p.id=s.support_id
                LEFT JOIN t_customer c ON c.id=p.customer_id WHERE s.support_id=?
                """).param(id).query((row, number) -> {
                    var reasons = new ArrayList<String>(2);
                    if (row.getBoolean("pending_customer")) reasons.add("CUSTOMER");
                    if (row.getBoolean("pending_conflict")) reasons.add("CONFLICT");
                    return new View(row.getString("danh"), parse(row.getString("raw_rows"), JsonNode.class),
                            row.getString("content_hash"), row.getObject("synced_at", LocalDateTime.class), reasons,
                            row.getObject("customer_id", Long.class), row.getString("original_name"), row.getLong("version"),
                            row.getString("expected_state"), row.getObject("expected_date", LocalDate.class));
                }).optional();
    }

    boolean hasSource(long id) {
        return jdbc.sql("SELECT EXISTS(SELECT 1 FROM t_presales_oa_source WHERE support_id=?)")
                .param(id).query(Boolean.class).single();
    }

    boolean hasManualDivergence(Stored support, List<Long> owners, Source source) {
        return !divergence(support, owners, source).isEmpty();
    }

    @Override
    public void afterManualChange(Stored after, List<Long> afterOwners, boolean ownersTouched, boolean adminReopened) {
        com.prdmanage.module.access.OaSourcePolicy.requireManual(hasSource(after.id()));
    }

    private ObjectNode divergence(Stored support, List<Long> owners, Source source) {
        var result = JsonNodeFactory.instance.objectNode();
        var applied = source.applied();
        var mapping = source.mapping();
        difference(result, "title", support.title(), applied.title());
        difference(result, "requirement", support.requirementHtml(), applied.requirementHtml());
        difference(result, "solution", support.solutionHtml(), applied.solutionHtml());
        difference(result, "report", support.reportHtml(), applied.reportHtml());
        difference(result, "customer", support.customerId(), applied.customerId());
        difference(result, "project", support.integrationProjectId(), mapping.projectId());
        difference(result, "applicant", support.proposedBy(), mapping.proposedBy());
        difference(result, "date", support.proposedOn(), mapping.proposedOn());
        difference(result, "owners", owners, mapping.ownerIds());
        return result;
    }

    private void difference(ObjectNode node, String name, Object current, Object applied) {
        if (!Objects.equals(current, applied)) node.set(name, json.valueToTree(current));
    }

    private <T> T parse(String content, Class<T> type) {
        try {
            return json.readValue(content, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("售前 OA 来源内容格式错误", e);
        }
    }
}
