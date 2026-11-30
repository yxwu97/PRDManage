package com.prdmanage.module.presales;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.module.presales.PresalesMapper.Stored;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class OaPresalesSourceMapper implements PresalesSourceHook {
    private static final String READ = """
            SELECT support_id,content_hash,applied_values,mapping_values,pending_customer,pending_conflict,
                customer_confirmed,reviewed_hash FROM t_presales_oa_source
            """;

    record Applied(String title, String requirementHtml, String solutionHtml, String reportHtml, Long customerId) {
        static final Applied EMPTY = new Applied(null, null, null, null, null);
    }

    record Mapping(Long proposedBy, LocalDate proposedOn, Long projectId,
                   List<Long> ownerIds, boolean ownersConfirmed, String reviewedValues, boolean historicalClosed) {
        static final Mapping EMPTY = new Mapping(null, null, null, List.of(), false, null, false);

        Mapping {
            ownerIds = ownerIds == null ? List.of() : List.copyOf(ownerIds);
        }

        Mapping withoutReview() {
            return new Mapping(proposedBy, proposedOn, projectId, ownerIds, ownersConfirmed, null, historicalClosed);
        }
    }

    record Source(long supportId, String hash, Applied applied, Mapping mapping, boolean pendingCustomer,
                  boolean pendingConflict, boolean customerConfirmed, String reviewedHash) {
        boolean pending() { return pendingCustomer || pendingConflict; }
    }

    record View(String danh, JsonNode rawRows, String contentHash, LocalDateTime syncedAt, List<String> pendingReasons,
                Long customerId, String customerName, long version) {}

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final BusinessClock clock;

    OaPresalesSourceMapper(JdbcClient jdbc, ObjectMapper json, BusinessClock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    Optional<Source> find(String danh, boolean lock) {
        return jdbc.sql(READ + " WHERE danh=?" + (lock ? " FOR UPDATE" : "")).param(danh).query(this::read).optional();
    }

    Optional<Source> byId(long id) {
        return jdbc.sql(READ + " WHERE support_id=? FOR UPDATE").param(id).query(this::read).optional();
    }

    private Source read(ResultSet row, int number) throws SQLException {
        String rawMapping = row.getString("mapping_values");
        return new Source(row.getLong("support_id"), row.getString("content_hash"),
                parse(row.getString("applied_values"), Applied.class),
                rawMapping == null ? Mapping.EMPTY : parse(rawMapping, Mapping.class),
                row.getBoolean("pending_customer"), row.getBoolean("pending_conflict"),
                row.getBoolean("customer_confirmed"), row.getString("reviewed_hash"));
    }

    void save(boolean insert, long supportId, OaPresalesBatch.Item item, String hash,
              Applied applied, Mapping mapping, boolean pendingCustomer, boolean pendingConflict) {
        String statement = insert ? """
                INSERT INTO t_presales_oa_source (support_id,danh,raw_rows,synced_at,content_hash,applied_values,
                    mapping_values,pending_customer,pending_conflict)
                VALUES (:id,:danh,:rows,:now,:hash,:applied,:mapping,:customer,:conflict)
                """ : """
                UPDATE t_presales_oa_source SET raw_rows=:rows,synced_at=:now,content_hash=:hash,
                    applied_values=:applied,mapping_values=:mapping,pending_customer=:customer,
                    pending_conflict=:conflict,reviewed_hash=NULL
                WHERE support_id=:id AND danh=:danh
                """;
        jdbc.sql(statement).param("id", supportId).param("danh", item.danh()).param("rows", item.rows().toString())
                .param("now", clock.utcDateTime()).param("hash", hash).param("applied", json.valueToTree(applied).toString())
                .param("mapping", json.valueToTree(mapping).toString()).param("customer", pendingCustomer)
                .param("conflict", pendingConflict).update();
    }

    void flagManualDivergence(long supportId) {
        jdbc.sql("UPDATE t_presales_oa_source SET pending_conflict=TRUE,synced_at=? WHERE support_id=?")
                .params(clock.utcDateTime(), supportId).update();
    }

    void markHistoricalClosed(long supportId) {
        jdbc.sql("""
                UPDATE t_presales_oa_source
                SET mapping_values=JSON_SET(COALESCE(mapping_values,JSON_OBJECT()),'$.historicalClosed',CAST('true' AS JSON))
                WHERE support_id=:id
                """).param("id", supportId).update();
    }

    Optional<View> view(long id) {
        return jdbc.sql("""
                SELECT s.danh,s.raw_rows,s.content_hash,s.synced_at,s.pending_customer,s.pending_conflict,
                       p.version,p.customer_id,c.original_name
                FROM t_presales_oa_source s JOIN t_presales_support p ON p.id=s.support_id
                LEFT JOIN t_customer c ON c.id=p.customer_id WHERE s.support_id=?
                """).param(id).query((row, number) -> {
                    var reasons = new ArrayList<String>(2);
                    if (row.getBoolean("pending_customer")) reasons.add("CUSTOMER");
                    if (row.getBoolean("pending_conflict")) reasons.add("CONFLICT");
                    return new View(row.getString("danh"), parse(row.getString("raw_rows"), JsonNode.class),
                            row.getString("content_hash"), row.getObject("synced_at", LocalDateTime.class), reasons,
                            row.getObject("customer_id", Long.class), row.getString("original_name"), row.getLong("version"));
                }).optional();
    }

    void acknowledge(Stored support, List<Long> owners, Source source) {
        jdbc.sql("""
                UPDATE t_presales_oa_source SET reviewed_hash=?,pending_conflict=FALSE,
                    mapping_values=JSON_SET(COALESCE(mapping_values,JSON_OBJECT()),'$.reviewedValues',?)
                WHERE support_id=?
                """).params(source.hash(), fingerprint(divergence(support, owners, source)), support.id()).update();
    }

    void confirmCustomer(long id, boolean pending) {
        jdbc.sql("UPDATE t_presales_oa_source SET customer_confirmed=TRUE,pending_customer=? WHERE support_id=?")
                .params(pending, id).update();
    }

    boolean hasManualDivergence(Stored support, List<Long> owners, Source source) {
        return !divergence(support, owners, source).isEmpty();
    }

    @Override
    public void afterManualChange(Stored after, List<Long> afterOwners, boolean ownersTouched, boolean adminReopened) {
        var source = byId(after.id()).orElse(null);
        if (source == null) return;
        boolean clearReview = source.reviewedHash() != null
                && !Objects.equals(source.mapping().reviewedValues(), fingerprint(divergence(after, afterOwners, source)));
        boolean confirmOwners = ownersTouched && !source.mapping().ownersConfirmed();
        if (source.mapping().historicalClosed() && adminReopened) {
            jdbc.sql("""
                    UPDATE t_presales_oa_source
                    SET mapping_values=JSON_REMOVE(mapping_values,'$.historicalClosed')
                    WHERE support_id=:id
                    """).param("id", after.id()).update();
        }
        if (!clearReview && !confirmOwners) return;
        jdbc.sql("""
                UPDATE t_presales_oa_source SET reviewed_hash=IF(:clear,NULL,reviewed_hash),
                    mapping_values=IF(:owners,JSON_SET(COALESCE(mapping_values,JSON_OBJECT()),
                        '$.ownersConfirmed',CAST('true' AS JSON)),mapping_values)
                WHERE support_id=:id
                """).param("clear", clearReview).param("owners", confirmOwners).param("id", after.id()).update();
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

    private static String fingerprint(ObjectNode values) {
        return HexFormat.of().formatHex(OaPresalesBatch.sha256().digest(values.toString().getBytes(StandardCharsets.UTF_8)));
    }

    private <T> T parse(String content, Class<T> type) {
        try {
            return json.readValue(content, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("售前 OA 来源内容格式错误", e);
        }
    }
}
