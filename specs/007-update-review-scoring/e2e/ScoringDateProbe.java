package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.OaExpectedDate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.GeneratedKeyHolder;

import java.math.BigDecimal;
import java.sql.DriverManager;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** T020/T022. Run with the 1.31.0 backend test classpath on an isolated V38 fixture. */
public final class ScoringDateProbe {
    private static final LocalDate PLAN = LocalDate.of(2026, 12, 15);
    private static final LocalDate DONE = PLAN.plusDays(2);
    private static final long OWNER = 991001L;
    private static final String MISSING = "缺预计完成日期，不判延期，不计无逾期奖励数量";

    private record Sample(String value, String state, LocalDate plan, String reason) {}

    // Ordered like successive observations of the same OA document. null value = field absent.
    private static final List<Sample> SAMPLES = List.of(
            new Sample(null, "MISSING", null, MISSING),
            new Sample(PLAN.toString(), "VALUE", PLAN, "当月完成"),
            new Sample(null, "CARRIED", PLAN, "当月完成"),
            new Sample("2026-02-30", "INVALID", PLAN, "当月完成，预计完成日期异常，沿用最近可信 OA 日期"),
            new Sample("", "CLEARED", null, MISSING),
            new Sample(null, "MISSING", null, MISSING),
            new Sample("2026-02-30", "INVALID", null, "预计完成日期异常且无可信日期，来源字段冲突"),
            new Sample(PLAN.toString(), null, null, MISSING));

    private static void check(boolean match, String label) {
        if (!match) throw new AssertionError(label);
    }

    public static void main(String[] args) throws Exception {
        var env = System.getenv();
        String name = env.get("PRD_DB_NAME");
        String port = env.get("PRD_DB_PORT");
        check("127.0.0.1".equals(env.get("PRD_DB_HOST")) && !env.containsKey("PRD_JDBC_URL")
                && ("prdmanage_review_e2e7".equals(name) && "23437".equals(port)
                || "prdmanage_performance_it".equals(name) && "23327".equals(port)), "not an isolated fixture");
        String url = "jdbc:mysql://127.0.0.1:" + port + "/" + name
                + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true";
        try (var connection = DriverManager.getConnection(url, env.get("PRD_DB_USER"), env.get("PRD_DB_PASSWORD"))) {
            var db = JdbcClient.create(new SingleConnectionDataSource(connection, true));
            check((name + ":" + port).equals(db.sql("SELECT CONCAT(DATABASE(),':',@@port)")
                    .query(String.class).single()), "unexpected server");
            db.sql("SELECT scoring_from_month FROM t_review_cutover WHERE id=1").query().singleRow();
            String key = "probe007-" + UUID.randomUUID();
            connection.setAutoCommit(false);
            try {
                exercise(db, key, "SER01", "06任务关闭", "TJRQ05D");
                exercise(db, key, "SER02", "08任务关闭审批", "TJRQ05");
            } finally {
                connection.rollback();
            }
            check(db.sql("SELECT COUNT(*) FROM t_review_oa_fact WHERE danh=?").param(key)
                    .query(Long.class).single() == 0, "probe rollback");
            System.out.println("PASS T020/T022 SER01+SER02 16 checks, rolled back");
        }
    }

    private static void exercise(JdbcClient db, String key, String type, String node, String field) {
        var mapper = new ReviewOaFactMapper(db, new BusinessClock());
        LocalDate previous = null;
        for (Sample sample : SAMPLES) {
            String label = type + "/" + (sample.state == null ? "SQL_NULL" : sample.state);
            var rows = JsonNodeFactory.instance.arrayNode();
            var data = rows.addObject().put("NODENAME", node).put(field, DONE.toString());
            if (sample.value != null) data.put("YUJWCRQ", sample.value);
            var basis = OaExpectedDate.resolve(rows, previous);
            if (sample.state != null) {
                check(sample.state.equals(basis.state()) && Objects.equals(sample.plan, basis.date()),
                        label + " resolver");
            }
            previous = basis.date();
            var holder = new GeneratedKeyHolder();
            db.sql("""
                    INSERT INTO t_presales_oa_sync_run(workflow_type,started_by,config_snapshot,status,stage,
                        started_at,finished_at)
                    SELECT ?,MIN(id),'{}','SUCCEEDED','DONE','2026-12-17','2026-12-17' FROM t_user
                    """).param(type).update(holder);
            long run = Objects.requireNonNull(holder.getKey()).longValue();
            mapper.observeSnapshot(type, key, OWNER, run, rows, List.of(OWNER), basis);
            if (sample.state == null) {
                // Simulate a pre-V37 fact. Its non-null legacy plan must not leak into V3.
                check(db.sql("""
                        UPDATE t_review_oa_fact SET expected_state=NULL
                        WHERE workflow_type=? AND danh=? AND run_id=? AND plan_on IS NOT NULL
                        """).params(type, key, run).update() == 1, label + " legacy fact");
            }
            var task = mapper.load(DONE, true, true).stream()
                    .filter(t -> type.equals(t.sourceType()) && key.equals(t.sourceKey())).findFirst().orElseThrow();
            check(task.sourceVersion().equals(Long.toString(run)) && DONE.equals(task.completedOn())
                    && Objects.equals(task.plannedOn(), sample.plan), label + " mapped dates");
            boolean pending = "INVALID".equals(sample.state) && sample.plan == null;
            check(task.state().equals(pending ? "PENDING" : "INCLUDED")
                    && sample.reason.equals(task.reason()), label + " classification: " + task.reason());
            var scoped = ReviewTaskSelection.adjusted(List.of(task), Set.of(OWNER), OWNER, Map.of(), true);
            var totals = MonthlyReviewScorer.totals(true, scoped);
            int planned = sample.plan == null ? 0 : 1;
            check(totals.completed() == (pending ? 0 : 1) && totals.planned() == planned
                    && task.overdueDays() == 2 * planned
                    && totals.deduction().compareTo(BigDecimal.valueOf(planned)) == 0, label + " N/M/D");
            var result = ReviewRuleSet.V3.tasks(true, BigDecimal.valueOf(50), scoped, false);
            check(result.score().compareTo(BigDecimal.valueOf(50 - planned)) == 0, label + " score");
            System.out.printf("%s %s N=%d M=%d D=%s days=%d%n", label, task.state(), totals.completed(),
                    totals.planned(), totals.deduction(), task.overdueDays());
        }
    }
}
