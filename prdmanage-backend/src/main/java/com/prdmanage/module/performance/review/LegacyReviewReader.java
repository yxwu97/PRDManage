package com.prdmanage.module.performance.review;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Reuse the two original scoring queries, resolving only allowlisted inputs to the activated batch. */
@Component
public class LegacyReviewReader {
    private final ReviewPeriodMapper periods;
    private final JdbcClient db;
    private static final Pattern INPUTS = Pattern.compile("\\b(" +
            String.join("|", ReviewArchiveMapper.INPUTS.keySet()) + ")\\b");

    public LegacyReviewReader(ReviewPeriodMapper periods, JdbcClient db) {
        this.periods = periods;
        this.db = db;
    }

    public JdbcClient.StatementSpec sql(String query) {
        var config = periods.cutover();
        if (!config.active()) return db.sql(query);
        // All source identifiers come from application SQL. Keep current ACL subqueries separate.
        var tables = new LinkedHashSet<String>();
        String replay = INPUTS.matcher(query).replaceAll(match -> {
            tables.add(match.group());
            return "history_" + match.group();
        }).replace("current_acl_", "");
        if (tables.isEmpty()) return db.sql(replay);
        var ctes = new StringJoiner(", ");
        for (String table : tables) {
            if (table.equals("t_performance_adjustment")) {
                ctes.add("history_t_performance_adjustment AS (SELECT a.*,live.create_time,live.update_time,live.version "
                        + "FROM t_review_snapshot_performance_adjustment a LEFT JOIN t_performance_adjustment live ON live.id=a.id "
                        + "WHERE a.archive_batch=:historyBatch)");
                continue;
            }
            ctes.add("history_" + table + " AS (SELECT " + ReviewArchiveMapper.INPUTS.get(table)
                    + " FROM " + ReviewArchiveMapper.snapshot(table) + " WHERE archive_batch=:historyBatch)");
        }
        String body = replay.stripLeading();
        String prefix = body.startsWith("WITH RECURSIVE ") ? "WITH RECURSIVE " : "WITH ";
        String sql = prefix + ctes + (body.startsWith(prefix) ? ", " + body.substring(prefix.length()) : " " + body);
        return db.sql(sql).param("historyBatch", config.archiveBatch());
    }

    public SqlScope intersect(CurrentUser actor, String module, String table, String alias, SqlScope current) {
        var config = periods.cutover();
        if (!config.active()) return current;
        String key = alias + "History";
        var params = new HashMap<String,Object>(current.parameters());
        params.put(key + "Batch", config.archiveBatch());
        params.put(key + "Actor", actor.id());
        params.put(key + "Module", module + ":");
        String historical = "EXISTS (SELECT 1 FROM t_review_legacy_fact h WHERE h.archive_batch=:" + key
                + "Batch AND h.dimension='ACCESS' AND h.user_id=:" + key
                + "Actor AND h.source_key=CONCAT(:" + key + "Module," + alias + ".id))";
        if (current.predicate().replace(" ", "").equals("1=1")) return new SqlScope(historical, params);
        String live = "SELECT " + alias + ".id FROM " + table + " " + alias + " WHERE " + current.predicate();
        live = INPUTS.matcher(live).replaceAll("current_acl_$1");
        return new SqlScope(historical + " AND " + alias + ".id IN (" + live + ")", params);
    }

    public boolean previouslyVisible(CurrentUser actor, String module, long id) {
        var cut = periods.cutover();
        if (!cut.active()) return true;
        return db.sql("""
                SELECT EXISTS(SELECT 1 FROM t_review_legacy_fact
                    WHERE archive_batch=? AND dimension='ACCESS' AND user_id=? AND source_key=?)
                """).params(cut.archiveBatch(), actor.id(), module + ":" + id).query(Boolean.class).single();
    }
}
