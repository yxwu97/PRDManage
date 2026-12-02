package com.prdmanage.module.issue;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.module.issue.IssueTypes.WorkOrderFields;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class OaIssueSourceMapper {
    static final int MAPPING_VERSION = 5;

    record Mapping(Long proposedBy, LocalDate proposedOn, boolean proposerFallback, boolean dateFallback,
                   Long projectId, String solutionHtml, WorkOrderFields fields, List<Long> ownerIds,
                   boolean ownersConfirmed, boolean productConfirmed, boolean historicalClosed) {
        static final Mapping EMPTY = new Mapping(null, null, false, false, null, null, WorkOrderFields.EMPTY,
                List.of(), false, false, false);

        Mapping {
            if (fields == null) fields = WorkOrderFields.EMPTY;
            if (ownerIds == null) ownerIds = List.of();
        }

        Mapping withOwners(List<Long> ids, boolean confirmed) {
            return new Mapping(proposedBy, proposedOn, proposerFallback, dateFallback, projectId, solutionHtml,
                    fields, ids, confirmed, productConfirmed, historicalClosed);
        }

        Mapping withExpectedCompletionDate(LocalDate date) {
            return new Mapping(proposedBy, proposedOn, proposerFallback, dateFallback, projectId, solutionHtml,
                    fields.withExpectedCompletionDate(date), ownerIds, ownersConfirmed, productConfirmed, historicalClosed);
        }
    }
    record LegacyDefaults(Long proposedBy, LocalDate proposedOn) {}

    record Product(Long productId, Long deviceModelId, Long softwareProductId) {
        static final Product NONE = new Product(null, null, null);
        static Product current(IssueMapper.Stored row) {
            return new Product(row.productId(), row.deviceModelId(), row.softwareProductId());
        }
    }
    record Applied(String title, String problemHtml, Long customerId, Product product) {}
    record Flags(boolean customer, boolean product, boolean type, boolean conflict) {
        boolean pending() { return customer || product || type || conflict; }
        Flags withConflict(boolean added) {
            return added ? new Flags(customer, product, type, true) : this;
        }
    }
    record Source(long issueId, String hash, Applied applied, Flags flags,
                  boolean customerConfirmed, boolean typeConfirmed, int mappingVersion, Mapping mapping) {
        boolean needsLegacyDefaults() { return mappingVersion < 2; }
        boolean currentMapping() { return mappingVersion == MAPPING_VERSION; }
    }
    enum Result {
        CREATED("created_count"), UPDATED("updated_count"), UNCHANGED("unchanged_count"), FAILED("failed_count");
        final String column;
        Result(String column) { this.column = column; }
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final BusinessClock clock;
    OaIssueSourceMapper(JdbcClient jdbc, ObjectMapper json, BusinessClock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    Optional<Source> find(String danh, boolean lock) {
        return jdbc.sql("""
                SELECT issue_id,content_hash,applied_values,pending_customer,pending_product,pending_type,
                       pending_conflict,customer_confirmed,type_confirmed,mapping_version,mapping_values
                  FROM t_issue_oa_source WHERE danh=?
                """ + (lock ? " FOR UPDATE" : "")).param(danh).query((rs, n) -> {
                    try {
                        return new Source(rs.getLong(1), rs.getString(2), json.readValue(rs.getString(3), Applied.class),
                                new Flags(rs.getBoolean(4),rs.getBoolean(5),rs.getBoolean(6),rs.getBoolean(7)),
                                rs.getBoolean(8), rs.getBoolean(9), rs.getInt(10),
                                rs.getString(11) == null ? Mapping.EMPTY : json.readValue(rs.getString(11), Mapping.class));
                    } catch (JsonProcessingException e) {
                        throw new IllegalStateException("OA 上次同步值格式错误", e);
                    }
                }).optional();
    }

    List<String> laggingDanhs() {
        return jdbc.sql("SELECT danh FROM t_issue_oa_source WHERE mapping_version<? ORDER BY issue_id")
                .param(MAPPING_VERSION).query(String.class).list();
    }

    Optional<JsonNode> laggingRawRows(String danh) {
        return jdbc.sql("SELECT raw_rows FROM t_issue_oa_source WHERE danh=? AND mapping_version<?")
                .params(danh, MAPPING_VERSION).query(String.class).optional().map(this::rows);
    }

    Long customer(String normalized) {
        return jdbc.sql("SELECT id FROM t_customer WHERE normalized_name=?")
                .param(normalized).query(Long.class).optional().orElse(null);
    }

    Long ensureCustomer(String original, String number) {
        if (original == null) return null;
        String name = OaIssueBatch.customerName(original);
        Long existing = customer(name);
        if (existing != null) return existing;
        if (number == null) throw new IllegalStateException("客户编号尚未分配");
        try {
            jdbc.sql("INSERT INTO t_customer (customer_no,normalized_name,original_name) VALUES (?,?,?)")
                    .params(number, name, original).update();
        } catch (DuplicateKeyException e) {
            existing = customer(name);
            if (existing != null) return existing;
            throw e;
        }
        return customer(name);
    }

    LegacyDefaults legacyDefaults(long issueId) {
        return jdbc.sql("""
                SELECT (SELECT actor_id FROM t_operation_log WHERE target_type='ISSUE' AND target_id=i.id
                    AND action='CREATE' ORDER BY create_time,id LIMIT 1) AS proposed_by,
                    DATE(DATE_ADD(i.create_time, INTERVAL 8 HOUR)) AS proposed_on
                FROM t_issue i WHERE i.id=:id
                """).param("id", issueId).query(LegacyDefaults.class).single();
    }

    boolean effectiveProduct(Long productId) {
        if (productId == null) return false;
        return jdbc.sql("SELECT EXISTS(SELECT 1 FROM t_product WHERE id=? AND status='ACTIVE')")
                .param(productId).query(Boolean.class).single();
    }

    void save(boolean insert, long issueId, OaIssueBatch.Item item, String hash, Applied applied, Mapping mapping,
              Flags flags, boolean replay) {
        String sql = insert ? """
                INSERT INTO t_issue_oa_source(issue_id,danh,raw_rows,synced_at,content_hash,applied_values,
                    pending_customer,pending_product,pending_type,pending_conflict,mapping_version,mapping_values)
                VALUES(:id,:danh,:rows,:now,:hash,:applied,:customer,:product,:type,:conflict,:mappingVersion,:mapping)
                """ : """
                UPDATE t_issue_oa_source SET reviewed_hash=IF(content_hash=:hash,reviewed_hash,NULL),
                    raw_rows=:rows,synced_at=IF(:replay,synced_at,:now),content_hash=:hash,applied_values=:applied,
                    pending_customer=:customer,pending_product=:product,pending_type=:type,
                    pending_conflict=:conflict,mapping_version=:mappingVersion,mapping_values=:mapping
                WHERE issue_id=:id AND danh=:danh
                """;
        var statement = jdbc.sql(sql);
        if (!insert) statement.param("replay", replay);
        statement.param("id", issueId).param("danh", item.danh()).param("rows", item.rows().toString())
                .param("now", clock.utcDateTime()).param("hash", hash).param("applied", json.valueToTree(applied).toString())
                .param("customer", flags.customer).param("product", flags.product).param("type", flags.type)
                .param("conflict", flags.conflict).param("mappingVersion", MAPPING_VERSION)
                .param("mapping", json.valueToTree(mapping).toString()).update();
    }

    record View(String danh, JsonNode rawRows, String contentHash, LocalDateTime syncedAt,
                List<String> pendingReasons, Long customerId, String customerName, long version) {}

    Optional<View> view(long issueId) {
        return jdbc.sql("""
                SELECT s.*, i.version, i.customer_id, c.original_name FROM t_issue_oa_source s
                  JOIN t_issue i ON i.id=s.issue_id LEFT JOIN t_customer c ON c.id=i.customer_id
                 WHERE s.issue_id=?
                """).param(issueId).query((rs, n) -> {
                    var reasons = new ArrayList<String>(4);
                    if (rs.getBoolean("pending_customer")) reasons.add("CUSTOMER");
                    if (rs.getBoolean("pending_product")) reasons.add("PRODUCT");
                    if (rs.getBoolean("pending_type")) reasons.add("TYPE");
                    if (rs.getBoolean("pending_conflict")) reasons.add("CONFLICT");
                    return new View(rs.getString("danh"), rows(rs.getString("raw_rows")), rs.getString("content_hash"),
                            rs.getObject("synced_at", LocalDateTime.class), reasons, rs.getObject("customer_id", Long.class),
                            rs.getString("original_name"), rs.getLong("version"));
                }).optional();
    }

    private JsonNode rows(String raw) {
        try {
            return json.readTree(raw);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("OA 来源行格式错误", e);
        }
    }

    void acknowledge(long id, String hash) {
        jdbc.sql("UPDATE t_issue_oa_source SET reviewed_hash=?,pending_conflict=FALSE WHERE issue_id=?")
                .params(hash, id).update();
    }

    boolean flagExpectedDateConflict(long issueId, String hash) {
        return jdbc.sql("""
                UPDATE t_issue_oa_source SET pending_conflict=TRUE
                 WHERE issue_id=:id AND NOT pending_conflict AND (reviewed_hash IS NULL OR reviewed_hash<>:hash)
                """).param("id", issueId).param("hash", hash).update() == 1;
    }

    void confirmCustomer(long id, Long customer) {
        jdbc.sql("UPDATE t_issue SET customer_id=:customer,version=version+1,update_time=:now WHERE id=:id")
                .param("customer", customer).param("now", clock.utcDateTime()).param("id", id).update();
        jdbc.sql("UPDATE t_issue_oa_source SET customer_confirmed=TRUE,pending_customer=FALSE WHERE issue_id=?")
                .param(id).update();
    }

    void markHistoricalClosed(long issueId) {
        jdbc.sql("""
                UPDATE t_issue_oa_source
                SET mapping_values=JSON_SET(COALESCE(mapping_values, JSON_OBJECT()), '$.historicalClosed', CAST('true' AS JSON))
                WHERE issue_id=:id
                """).param("id", issueId).update();
    }

    void clearHistoricalClosed(long issueId) {
        jdbc.sql("""
                UPDATE t_issue_oa_source SET mapping_values=JSON_REMOVE(mapping_values, '$.historicalClosed')
                WHERE issue_id=:id AND JSON_CONTAINS_PATH(mapping_values, 'one', '$.historicalClosed')
                """).param("id", issueId).update();
    }

    void flagHistoricalArchiveConflict(long issueId) {
        jdbc.sql("UPDATE t_issue_oa_source SET pending_conflict=TRUE WHERE issue_id=:id AND NOT pending_conflict")
                .param("id", issueId).update();
    }

    void confirmOwners(long issueId) {
        jdbc.sql("""
                UPDATE t_issue_oa_source
                SET mapping_values=JSON_SET(COALESCE(mapping_values, JSON_OBJECT()), '$.ownersConfirmed', CAST('true' AS JSON))
                WHERE issue_id=?
                """).param(issueId).update();
    }

    void afterEdit(long issueId, boolean confirmType, Product before, Product after) {
        if (confirmType) {
            jdbc.sql("UPDATE t_issue_oa_source SET type_confirmed=TRUE,pending_type=FALSE WHERE issue_id=? AND pending_type")
                    .param(issueId).update();
        }
        if (before.equals(after)) return;
        var raw = jdbc.sql("SELECT raw_rows FROM t_issue_oa_source WHERE issue_id=?")
                .param(issueId).query(String.class).optional();
        if (raw.isEmpty()) return;
        boolean pending = false;
        if (!effectiveProduct(after.productId())) {
            for (var row : rows(raw.get())) {
                if (!OaIssueBatch.productCandidate(row).isEmpty()) {
                    pending = true;
                    break;
                }
            }
        }
        boolean hardwareChanged = !Objects.equals(before.productId(), after.productId());
        jdbc.sql("""
                UPDATE t_issue_oa_source SET pending_product=:pending,
                    mapping_values=IF(:hardwareChanged,
                        JSON_SET(COALESCE(mapping_values, JSON_OBJECT()), '$.productConfirmed', CAST('true' AS JSON)),
                        mapping_values)
                WHERE issue_id=:id
                """).param("pending", pending).param("hardwareChanged", hardwareChanged).param("id", issueId).update();
    }

    void count(long runId, Result result, boolean pending) {
        String sql = "UPDATE t_oa_sync_run SET " + result.column + "=" + result.column
                + "+1,pending_count=pending_count+? WHERE id=? AND finished_at IS NULL";
        if (jdbc.sql(sql).params(pending ? 1 : 0, runId).update() != 1) {
            throw new IllegalStateException("批次已结束或不存在");
        }
    }

    void fail(long runId, OaIssueBatch.Item item, String stage, String code, String reason) {
        jdbc.sql("""
                INSERT INTO t_oa_sync_failure (run_id,danh,row_numbers,archive_date,stage,error_code,reason,raw_rows)
                VALUES (?,?,?,?,?,?,?,?)
                """).params(runId,item.danh(),json.valueToTree(item.numbers()).toString(),
                        String.join("、", item.values("GUIDRQ")),stage,code,reason,item.rows().toString()).update();
        count(runId, Result.FAILED, false);
    }
}
