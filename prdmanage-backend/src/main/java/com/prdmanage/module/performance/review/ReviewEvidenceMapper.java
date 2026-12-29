package com.prdmanage.module.performance.review;

import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.performance.review.ReviewEvidenceService.Event;
import com.prdmanage.module.performance.review.ReviewEvidenceService.Task;
import com.prdmanage.module.system.SystemChecks;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewEvidenceMapper {
    private final JdbcClient db;

    public ReviewEvidenceMapper(JdbcClient db) { this.db = db; }

    public record Line(long sheetId, BigDecimal base, BigDecimal bonus, BigDecimal deduction, BigDecimal score) {}

    public Optional<Line> line(ReviewPeriodMapper.Period period,long user,String indicator) {
        return db.sql("""
                SELECT s.id AS sheet_id,l.base,l.bonus,l.deduction,l.score
                FROM t_review_sheet s JOIN t_review_line l ON l.sheet_id=s.id
                JOIN t_review_member m ON m.month=s.month AND m.user_id=s.user_id AND m.in_roster=1
                WHERE s.month=? AND s.user_id=? AND s.revision=? AND l.indicator=?
                """).params(period.month(), user, period.revision(), indicator).query(Line.class).optional();
    }

    // Use sheet roles from the published revision, never live assignments or another leader's result.
    List<ReviewEvidenceService.Participant> averageParticipants(long sheet,String indicator) {
        return db.sql("""
            SELECT CAST(person.user_id AS CHAR) AS user_id,m.display_name,
                CASE WHEN person.id<>leader.id THEN line.score
                     WHEN line.actual IS NOT NULL THEN FLOOR(GREATEST(0,LEAST(2*line.base,
                         line.base+line.bonus-line.deduction))) END AS personal_score
            FROM t_review_sheet leader JOIN t_review_role role_l ON role_l.id=leader.role_id
            JOIN t_review_sheet person ON person.month=leader.month AND person.revision=leader.revision
            JOIN t_review_member m ON m.month=person.month AND m.user_id=person.user_id
            JOIN t_review_role role_p ON role_p.id=person.role_id
            JOIN t_review_line line ON line.sheet_id=person.id AND line.indicator=?
            WHERE leader.id=? AND role_l.code IN ('SUPPORT_LEAD','RD_LEAD')
                AND (person.id=leader.id OR role_p.code=REPLACE(role_l.code,'_LEAD','_MEMBER'))
            ORDER BY person.id=leader.id DESC,person.user_id
            """).params(indicator,sheet).query(ReviewEvidenceService.Participant.class).list();
    }

    public boolean confirmedZero(long sheet,String indicator) {
        return db.sql("""
                SELECT EXISTS(SELECT 1 FROM t_review_event WHERE sheet_id=? AND indicator=? AND status='ZERO')
                """).params(sheet, indicator).query(Boolean.class).single();
    }

    public PageResult<Event> events(long sheet, String indicator, SystemChecks.Page paging, boolean details) {
        String from = """
                FROM t_review_event e JOIN t_review_sheet s ON s.id=e.sheet_id
                LEFT JOIN t_review_adjustment_change c ON c.id=e.adjustment_change_id
                    AND c.month=s.month AND c.user_id=s.user_id AND c.to_revision<=s.revision
                    AND c.indicator=e.indicator AND c.event_key=e.event_key AND c.operation IN ('ADD','EDIT')
                WHERE e.sheet_id=? AND e.indicator=? AND e.status <> 'ZERO'
                """;
        int total = db.sql("SELECT COUNT(*) " + from).params(sheet, indicator).query(Integer.class).single();
        var rows = db.sql("""
                SELECT e.event_key,e.kind,e.quantity,e.recognized_points,e.provider,e.evidence_ref,
                    IF(?,e.description,NULL) AS description,IF(?,CAST(c.id AS CHAR),NULL) AS change_id
                """ + from + " ORDER BY e.event_key LIMIT ? OFFSET ?")
                .params(details, details, sheet, indicator, paging.size(), paging.offset())
                .query(Event.class).list();
        return new PageResult<>(rows, total, paging.number(), paging.size());
    }

    public PageResult<Task> tasks(Map<TargetType,SqlScope> scopes, ReviewPeriodMapper.Period period, long sheet,
                                   String indicator, SystemChecks.Page paging, boolean details) {
        Map<String,Object> params = new HashMap<>();
        params.put("sheet", sheet);
        params.put("indicator", indicator);
        params.put("month", period.month());
        params.put("revision", period.revision());
        String from = """
                FROM t_review_task t JOIN t_review_input i ON i.id=t.input_id
                JOIN t_review_sheet s ON s.id=t.sheet_id AND s.month=i.month AND s.revision=i.revision
                LEFT JOIN t_review_adjustment_change c ON c.id=t.adjustment_change_id
                    AND c.month=s.month AND c.user_id=s.user_id AND c.to_revision<=s.revision AND c.indicator=t.indicator
                    AND c.source_type=i.source_type AND c.source_key=i.source_key AND c.operation IN ('SET','RESTORE')
                """ + ReviewAccessMapper.FACT + """
                WHERE t.sheet_id=:sheet AND t.indicator=:indicator AND i.month=:month AND i.revision=:revision
                """;
        if (!scopes.isEmpty()) {
            var sources = ReviewAccessMapper.sources(scopes,false,false);
            from += " AND " + sources.predicate();
            params.putAll(sources.parameters());
        }
        int total = db.sql("SELECT COUNT(*) " + from).params(params).query(Integer.class).single();
        var rows = db.sql("""
                SELECT i.source_type,i.source_key,
                    COALESCE(i.business_no,IF(i.source_type='RD_TASK',NULL,i.source_key)) AS business_no,
                    IF(i.source_type<>'RD_TASK' AND i.label=i.source_key,NULL,i.label) AS label,f.node_name,i.planned_on,i.completed_on,
                    f.completion_field,i.overdue_days,i.state,i.reason,t.effective_deduction,
                    c.fixed_deduction,c.description,c.id AS change_id
                """ + from + " ORDER BY t.input_id LIMIT :size OFFSET :offset")
                .params(params).param("size", paging.size()).param("offset", paging.offset())
                .query((rs, index) -> task(rs,period.cutoffDate(),details)).list();
        return new PageResult<>(rows, total, paging.number(), paging.size());
    }

    private Task task(ResultSet rs,LocalDate cutoff,boolean details) throws SQLException {
        int days = rs.getInt("overdue_days");
        var done = rs.getObject("completed_on", LocalDate.class);
        var end = days == 0 ? null : done == null || done.isAfter(cutoff) ? cutoff : done;
        var start = end == null ? null : end.minusDays(days - 1L);
        var original = ReviewAdjustmentDecision.original(days);
        var fixed = details ? rs.getBigDecimal("fixed_deduction") : null;
        var effective = rs.getBigDecimal("effective_deduction");
        if (effective == null) effective = original;
        return new Task(rs.getString("source_type"),rs.getString("source_key"),rs.getString("business_no"),
                rs.getString("label"),rs.getString("node_name"),rs.getObject("planned_on",LocalDate.class),done,
                rs.getString("completion_field"),days,start,end,effective,rs.getString("state"),rs.getString("reason"),
                original,fixed,effective,ReviewAdjustmentDecision.limitReason(original,fixed),
                details ? rs.getString("description") : null,details ? rs.getString("change_id") : null);
    }
}
