package com.prdmanage.module.performance.adjustment;

import com.prdmanage.module.performance.review.LegacyReviewReader;

import static com.prdmanage.module.performance.PerformanceEvaluationRules.*;
import static com.prdmanage.module.performance.adjustment.PerformanceAdjustmentTypes.*;

import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.system.SystemChecks;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class PerformanceAdjustmentMapper {
    private static final Pattern FOUR_TUPLE_KEY = Pattern.compile("for key '(?:[^']+\\.)?uq_perf_adj_four_tuple'$");
    private static final String MONTH_START = "STR_TO_DATE(CONCAT(a.assessment_month,'01'),'%Y%m%d')";
    private static final String STAT_END = "LEAST(:today,LAST_DAY(" + MONTH_START + "))";
    private static final String OVERDUE = """
            CASE WHEN i.id IS NOT NULL AND %s AND %s AND EXISTS (
                SELECT 1 FROM t_issue_participant owner
                WHERE owner.issue_id=i.id AND owner.role='OWNER' AND owner.user_id=a.user_id
            ) THEN %s ELSE 0 END AS overdue_days
            """.formatted(candidate("i", MONTH_START, STAT_END), pool("i", MONTH_START),
                    overdueDays("i", MONTH_START, STAT_END));
    private static final String BUSINESS_NO = "COALESCE(i.issue_no,s.support_no,r.project_no)";
    private static final String BUSINESS_NAME = "COALESCE(i.title,s.title,r.name)";
    private static final String FIELDS = """
            SELECT a.*,u.display_name AS user_name,u.user_no,adjuster.display_name AS adjusted_by_name,
                   %s AS business_no,%s AS business_name,(%s) AS business_readable,%s
            """;
    private static final String JOINS = """
            FROM t_performance_adjustment a
            JOIN t_user u ON u.id=a.user_id
            JOIN t_user adjuster ON adjuster.id=a.adjusted_by
            LEFT JOIN t_issue i ON a.module_type='ISSUE' AND i.id=a.business_id
            LEFT JOIN t_presales_support s ON a.module_type='PRESALES_SUPPORT' AND s.id=a.business_id AND s.workflow_type='SER01'
            LEFT JOIN t_rd_project r ON a.module_type='RD_PROJECT' AND r.id=a.business_id
            """;
    private static final String LIST_FILTER = """
            WHERE (%s) AND (:month IS NULL OR a.assessment_month=:month)
              AND (:module IS NULL OR a.module_type=:module) AND (:userId IS NULL OR a.user_id=:userId)
            """;
    private static final String MONTH_PERSON = "a.assessment_month=:month AND a.user_id=:userId";
    private static final String ROW_ORDER = " ORDER BY a.adjusted_on DESC,a.id DESC";
    private static final String SEARCH = """
              AND (a.description LIKE :q ESCAPE '!' OR ((%s)
                AND (%s LIKE :q ESCAPE '!' OR UPPER(%s) LIKE UPPER(:q) ESCAPE '!')))
            """;
    private static final String READABLE = """
            (i.id IS NOT NULL AND (%s)) OR (s.id IS NOT NULL AND (%s)) OR (r.id IS NOT NULL AND (%s))
            """;
    private static final String PROJECT_OWNERS = """
            SELECT id AS business_id,manager_id AS user_id,0 AS priority
            FROM t_rd_project WHERE id IN (:ids) AND manager_id IS NOT NULL
            UNION ALL
            SELECT project_id,user_id,1 FROM t_rd_project_member WHERE project_id IN (:ids)
            """;

    private final JdbcClient jdbc;

    private final LegacyReviewReader history;

    PerformanceAdjustmentMapper(JdbcClient jdbc, LegacyReviewReader history) {
        this.history=history;
        this.jdbc = jdbc;
    }

    List<String> legacyVisibility(String month, SqlScope people, BusinessScopes business) {
        var params=business.parameters();
        params.putAll(people.parameters());
        // The same archived joins and current ACL intersections as the list, independent of paging/search.
        return history.sql("SELECT CONCAT(a.id,':',a.user_id,':',IF(("+business.predicate()+"),1,0)) "
                + JOINS + " WHERE ("+people.predicate()+") AND a.assessment_month=:month ORDER BY a.id")
                .params(params).param("month",month).query(String.class).list();
    }

    PageResult<ArchivePerson> people(String month, SqlScope people, Long userId, String q, SystemChecks.Page page) {
        var params = new HashMap<String, Object>(people.parameters());
        params.put("month", month);
        String from = JOINS + " WHERE (" + people.predicate() + ") AND a.assessment_month=:month";
        if (userId != null) {
            from += " AND u.id=:selectedId";
            params.put("selectedId", userId);
        }
        if (SystemChecks.text(q) != null) {
            from += " AND (u.display_name LIKE :term ESCAPE '!' OR u.user_no LIKE :term ESCAPE '!')";
            params.put("term", SystemChecks.pattern(q));
        }
        int total = history.sql("SELECT COUNT(DISTINCT u.id) " + from).params(params).query(Integer.class).single();
        var rows = page.offset() < total
                ? history.sql("SELECT DISTINCT u.id,u.display_name,u.user_no " + from
                        + " ORDER BY u.display_name,u.id LIMIT :size OFFSET :offset")
                        .params(params).param("size", page.size()).param("offset", page.offset())
                        .query((rs, index) -> new ArchivePerson(rs.getLong(1), rs.getString(2), rs.getString(3))).list()
                : List.<ArchivePerson>of();
        return new PageResult<>(rows, total, page.number(), page.size());
    }

    PageResult<AdjustmentRow> list(AdjustmentQuery input, String month, SqlScope people, BusinessScopes business,
                                  LocalDate today, SystemChecks.Page page) {
        var params = business.parameters();
        params.putAll(people.parameters());
        params.put("month", month);
        params.put("module", input.moduleType() == null ? null : input.moduleType().name());
        params.put("userId", input.userId());
        String from = JOINS + LIST_FILTER.formatted(people.predicate());
        if (SystemChecks.text(input.q()) != null) {
            from += SEARCH.formatted(business.predicate(), BUSINESS_NAME, BUSINESS_NO);
            params.put("q", SystemChecks.pattern(input.q()));
        }
        int total = history.sql("SELECT COUNT(*) " + from).params(params).query(Integer.class).single();
        var rows = page.offset() < total
                ? read(from + ROW_ORDER + " LIMIT :size OFFSET :offset", business, today)
                        .params(params).param("size", page.size()).param("offset", page.offset())
                        .query(PerformanceAdjustmentMapper::readRow).list()
                : List.<AdjustmentRow>of();
        return new PageResult<>(rows, total, page.number(), page.size());
    }

    Optional<AdjustmentRow> get(long id, SqlScope people, BusinessScopes business, LocalDate today) {
        return read(JOINS + " WHERE a.id=:id AND (" + people.predicate() + ")", business, today)
                .param("id", id).params(people.parameters()).query(PerformanceAdjustmentMapper::readRow).optional();
    }

    List<Attachment> attachments(long id) {
        return jdbc.sql("""
                SELECT rel.file_id,f.original_name,f.media_type,f.size_bytes,f.upload_purpose AS purpose
                FROM t_performance_adjustment_attachment rel JOIN t_file f ON f.id=rel.file_id
                WHERE rel.adjustment_id=:id AND f.state='BOUND' ORDER BY rel.file_id
                """).param("id", id).query(Attachment.class).list();
    }

    Optional<String> targetName(long id, boolean share) {
        String sql = """
                SELECT CONCAT(INSERT(a.assessment_month,5,0,'-'),' · ',u.display_name)
                FROM t_performance_adjustment a JOIN t_user u ON u.id=a.user_id WHERE a.id=:id
                """;
        return jdbc.sql(sql + (share ? " FOR SHARE OF a" : "")).param("id", id).query(String.class).optional();
    }

    List<AdjustmentRow> userMonthRows(String month, long userId, BusinessScopes business, LocalDate today,
                                      SystemChecks.Page page) {
        return read(JOINS + " WHERE " + MONTH_PERSON + ROW_ORDER + " LIMIT :size OFFSET :offset", business, today)
                .param("month", month).param("userId", userId).param("size", page.size()).param("offset", page.offset())
                .query(PerformanceAdjustmentMapper::readRow).list();
    }

    List<AdjustmentRow> businessHistory(ModuleType module, long businessId, SqlScope people,
                                        BusinessScopes business, LocalDate today) {
        String filter = " WHERE a.module_type=:module AND a.business_id=:businessId AND (" + people.predicate() + ")";
        return read(JOINS + filter + ROW_ORDER, business, today).param("module", module.name())
                .param("businessId", businessId).params(people.parameters())
                .query(PerformanceAdjustmentMapper::readRow).list();
    }

    Optional<AdjustmentRow> findTuple(AdjustmentKey key, BusinessScopes business, LocalDate today) {
        String filter = " AND a.module_type=:module AND a.business_key=:businessKey";
        return read(JOINS + " WHERE " + MONTH_PERSON + filter, business, today)
                .param("month", key.assessmentMonth()).param("userId", key.userId()).param("module", key.moduleType().name())
                .param("businessKey", key.businessId() == null ? 0L : key.businessId())
                .query(PerformanceAdjustmentMapper::readRow).optional();
    }

    static boolean fourTupleConflict(DuplicateKeyException failure) {
        for (Throwable cause = failure.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getErrorCode() == 1062 && sql.getMessage() != null
                    && FOUR_TUPLE_KEY.matcher(sql.getMessage()).find()) return true;
        }
        return false;
    }

    Optional<LockedAdjustment> lock(long id) {
        return jdbc.sql("SELECT user_id,version FROM t_performance_adjustment WHERE id=:id FOR UPDATE")
                .param("id", id).query(LockedAdjustment.class).optional();
    }

    Optional<Boolean> personInScope(long id, SqlScope scope) {
        return history.sql("SELECT u.status='ACTIVE' FROM t_user u WHERE u.id=:id AND (" + scope.predicate() + ")")
                .param("id", id).params(scope.parameters()).query(Boolean.class).optional();
    }

    long insert(AdjustmentWrite data, long actorId, LocalDate today, LocalDateTime now) {
        var keys = new GeneratedKeyHolder();
        values(jdbc.sql("""
                INSERT INTO t_performance_adjustment (
                    user_id,assessment_month,module_type,business_id,adjustment_score,description,
                    adjusted_by,adjusted_on,create_time,update_time)
                VALUES (:userId,:month,:module,:businessId,:score,:description,:actor,:today,:now,:now)
                """), data, actorId, today, now).update(keys, "id");
        return keys.getKey().longValue();
    }

    int updateWithVersion(long id, AdjustmentWrite input, long actorId, LocalDate today, LocalDateTime now) {
        return values(jdbc.sql("""
                UPDATE t_performance_adjustment SET user_id=:userId,assessment_month=:month,module_type=:module,
                    business_id=:businessId,adjustment_score=:score,description=:description,
                    adjusted_by=:actor,adjusted_on=:today,update_time=:now,version=version+1
                WHERE id=:id AND version=:version
                """), input, actorId, today, now).param("id", id).param("version", input.version()).update();
    }

    int deleteWithVersion(long id, long version) {
        return jdbc.sql("DELETE FROM t_performance_adjustment WHERE id=:id AND version=:version")
                .param("id", id).param("version", version).update();
    }

    PageResult<BusinessOption> options(ModuleType module, SqlScope scope, String q, Long id, SystemChecks.Page page) {
        String from = """
                FROM %s target WHERE (%s) AND (:id IS NULL OR target.id=:id)
                  AND (target.%s LIKE :q ESCAPE '!' OR UPPER(target.%s) LIKE UPPER(:q) ESCAPE '!')
                """.formatted(module.table, scope.predicate(), module.nameColumn, module.numberColumn);
        if (module == ModuleType.PRESALES_SUPPORT) from += " AND target.workflow_type='SER01'";
        int total = optionQuery("SELECT COUNT(*) " + from, scope, q, id).query(Integer.class).single();
        if (page.offset() >= total) return new PageResult<>(List.of(), total, page.number(), page.size());
        String manager = module == ModuleType.RD_PROJECT ? "target.manager_id" : "NULL";
        String select = "SELECT target.id AS business_id,target.%s AS business_no,target.%s AS business_name,"
                .formatted(module.numberColumn, module.nameColumn) + manager + " AS manager_id ";
        var targets = optionQuery(select + from + " ORDER BY target.id DESC LIMIT :size OFFSET :offset", scope, q, id)
                .param("size", page.size()).param("offset", page.offset()).query(BusinessTarget.class).list();
        var ownerMap = owners(module, targets.stream().map(BusinessTarget::businessId).toList());
        var rows = targets.stream().map(target -> new BusinessOption(target.businessId(), target.businessNo(),
                target.businessName(), target.managerId(), ownerMap.getOrDefault(target.businessId(), List.of()))).toList();
        return new PageResult<>(rows, total, page.number(), page.size());
    }

    List<OwnerCandidate> owners(ModuleType module, long businessId) {
        return owners(module, List.of(businessId)).getOrDefault(businessId, List.of());
    }

    Map<Long, List<OwnerCandidate>> owners(ModuleType module, List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        String source = switch (module) {
            case ISSUE -> ticketOwners("t_issue_participant", "issue_id");
            case PRESALES_SUPPORT -> ticketOwners("t_presales_support_participant", "support_id");
            case RD_PROJECT -> PROJECT_OWNERS;
            case OTHER -> throw new IllegalArgumentException("其他类无关联业务");
        };
        return jdbc.sql("""
                SELECT owner.business_id,u.id AS user_id,u.display_name,u.user_no,d.name AS department_name
                FROM (%s) owner
                JOIN t_user u ON u.id=owner.user_id LEFT JOIN t_department d ON d.id=u.department_id
                GROUP BY owner.business_id,u.id,u.display_name,u.user_no,d.name
                ORDER BY owner.business_id,MIN(owner.priority),u.id
                """.formatted(source)).param("ids", ids)
                .query((rs, index) -> new BusinessOwner(rs.getLong("business_id"), new OwnerCandidate(
                        rs.getLong("user_id"), rs.getString("display_name"), rs.getString("user_no"),
                        rs.getString("department_name")))).list().stream()
                .collect(Collectors.groupingBy(BusinessOwner::businessId,
                        Collectors.mapping(BusinessOwner::candidate, Collectors.toList())));
    }

    private static String ticketOwners(String table, String fk) {
        return "SELECT %s AS business_id,user_id,0 AS priority FROM %s WHERE %s IN (:ids) AND role='OWNER'"
                .formatted(fk, table, fk);
    }

    private JdbcClient.StatementSpec read(String from, BusinessScopes business, LocalDate today) {
        return history.sql(FIELDS.formatted(BUSINESS_NO, BUSINESS_NAME, business.predicate(), OVERDUE) + from)
                .params(business.parameters()).param("today", today);
    }

    private JdbcClient.StatementSpec optionQuery(String sql, SqlScope scope, String q, Long id) {
        return jdbc.sql(sql).params(scope.parameters()).param("q", SystemChecks.pattern(q)).param("id", id);
    }

    private static JdbcClient.StatementSpec values(JdbcClient.StatementSpec statement, AdjustmentWrite data,
                                                   long actorId, LocalDate today, LocalDateTime now) {
        return statement.param("userId", data.userId()).param("month", data.assessmentMonth())
                .param("module", data.moduleType().name()).param("businessId", data.businessId())
                .param("score", data.adjustmentScore()).param("description", data.description())
                .param("actor", actorId).param("today", today).param("now", now);
    }

    static AdjustmentRow readRow(ResultSet rs, int row) throws SQLException {
        var deduction = signedDeduction(rs.getLong("overdue_days"));
        var score = rs.getBigDecimal("adjustment_score");
        boolean businessReadable = rs.getBoolean("business_readable");
        return new AdjustmentRow(rs.getLong("id"), rs.getString("assessment_month"), rs.getLong("user_id"),
                rs.getString("user_name"), rs.getString("user_no"), ModuleType.valueOf(rs.getString("module_type")),
                rs.getObject("business_id", Long.class), rs.getString("business_no"),
                businessReadable ? rs.getString("business_name") : null, businessReadable, deduction, score,
                deduction.add(score), rs.getString("description"), rs.getLong("adjusted_by"),
                rs.getString("adjusted_by_name"), rs.getObject("adjusted_on", LocalDate.class),
                rs.getObject("create_time", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                rs.getObject("update_time", LocalDateTime.class).toInstant(ZoneOffset.UTC), rs.getLong("version"));
    }

    record LockedAdjustment(long userId, long version) {
    }

    record BusinessScopes(SqlScope issue, SqlScope presales, SqlScope project) {
        String predicate() {
            return READABLE.formatted(issue.predicate(), presales.predicate(), project.predicate());
        }

        Map<String, Object> parameters() {
            var all = new HashMap<String, Object>();
            all.putAll(issue.parameters());
            all.putAll(presales.parameters());
            all.putAll(project.parameters());
            return all;
        }
    }

    private record BusinessTarget(long businessId, String businessNo, String businessName, Long managerId) {
    }

    private record BusinessOwner(long businessId, OwnerCandidate candidate) {
    }
}
