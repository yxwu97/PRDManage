package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.module.performance.review.ReviewAdjustmentDecision.Key;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewAdjustmentChangeMapper {
    private final JdbcClient db;
    private final ObjectMapper json;

    public ReviewAdjustmentChangeMapper(JdbcClient db,ObjectMapper json) {
        this.db=db;
        this.json=json;
    }

    Map<Key,ReviewAdjustmentDecision> decisions(LocalDate month,long revision) {
        var result=new HashMap<Key,ReviewAdjustmentDecision>();
        db.sql("""
            SELECT user_id,indicator,source_type,source_key,id,fixed_deduction FROM (
                SELECT user_id,indicator,source_type,source_key,id,fixed_deduction,
                    ROW_NUMBER() OVER(PARTITION BY user_id,indicator,source_type,source_key ORDER BY to_revision DESC,id DESC) AS pos
                FROM t_review_adjustment_change WHERE month=? AND to_revision<=? AND source_type IS NOT NULL
            ) d WHERE pos=1
            """).params(month,revision).query((rs,n)->{
                var key=new Key(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getString(4));
                result.put(key,new ReviewAdjustmentDecision(rs.getLong(5),rs.getBigDecimal(6)));
                return n;
            }).list();
        return result;
    }

    record TaskValue(Key key,long inputId,int days,BigDecimal fixed,BigDecimal actual,String description) {
        BigDecimal original() { return ReviewAdjustmentDecision.original(days); }
    }

    TaskValue task(long user,long sheet,String indicator,long inputId) {
        return db.sql("""
            SELECT i.source_type,i.source_key,i.overdue_days,c.fixed_deduction,t.effective_deduction,c.description
            FROM t_review_task t JOIN t_review_input i ON t.input_id=i.id
            LEFT JOIN t_review_adjustment_change c ON c.id=t.adjustment_change_id
            WHERE t.sheet_id=? AND t.indicator=? AND i.id=? AND i.state='INCLUDED' AND i.overdue_days>0
            """).params(sheet,indicator,inputId).query((rs,n)->new TaskValue(
                new Key(user,indicator,rs.getString(1),rs.getString(2)),inputId,rs.getInt(3),
                rs.getBigDecimal(4),rs.getBigDecimal(5),rs.getString(6))).optional().orElseThrow(ReviewErrors::missing);
    }

    ObjectNode summary(long sheet,String indicator) {
        return db.sql("""
            SELECT l.bonus,l.deduction,l.score,s.total FROM t_review_sheet s
            LEFT JOIN t_review_line l ON l.sheet_id=s.id AND l.indicator=? WHERE s.id=?
            """).params(indicator,sheet).query((rs,n)->json.createObjectNode()
                .put("bonus",rs.getBigDecimal(1)).put("deduction",rs.getBigDecimal(2))
                .put("score",rs.getBigDecimal(3)).put("total",rs.getBigDecimal(4))).single();
    }

    record Batch(LocalDate month,long revision,long user,String indicator,long sheet,LocalDate cutoff,
                 String rule,long actor,String requestId,boolean fromList,ObjectNode before,ObjectNode after) {}
    record Receipt(String changeId,Map<String,Object> locator) {}

    private long insert(Batch b,String operation,String type,String source,String event,BigDecimal fixed,
                        String description,JsonNode before,JsonNode after) {
        var keys=new GeneratedKeyHolder();
        // Also preserve the historical role's scoring mode on the empty side of an ADD or REMOVE.
        String mode="MANAGEMENT".equals(b.indicator)
                ? (after!=null?after:before).path("scoringMode").asText() : null;
        db.sql("""
            INSERT INTO t_review_adjustment_change(month,user_id,indicator,source_type,source_key,event_key,
                operation,origin,actor_id,request_id,from_revision,to_revision,cutoff_date,rule_version,
                fixed_deduction,description,before_value,after_value)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """).params(b.month,b.user,b.indicator,type,source,event,operation,b.fromList?"LIST":"SHEET",
                b.actor,b.requestId,b.revision-1,b.revision,b.cutoff,b.rule,fixed,description,
                snapshot(b.before,before,mode),snapshot(b.after,after,mode)).update(keys,"id");
        return Objects.requireNonNull(keys.getKey()).longValue();
    }

    private String snapshot(ObjectNode summary,JsonNode row,String mode) {
        var value=summary.deepCopy().put("present",row!=null && !row.isNull());
        if (mode!=null) value.put("scoringMode",mode);
        if (row instanceof ObjectNode item) value.setAll(item);
        return value.toString();
    }

    private ObjectNode value(TaskValue t,BigDecimal fixed,String description) {
        return json.createObjectNode().put("inputId",Long.toString(t.inputId))
            .put("sourceType",t.key.sourceType()).put("sourceKey",t.key.sourceKey())
            .put("originalDeduction",t.original()).put("overdueDays",t.days).put("fixedDeduction",fixed)
            .put("effectiveDeduction",t.actual==null?t.original():t.actual).put("description",description);
    }

    Receipt recordTask(Batch b,TaskValue old,long inputId,BigDecimal fixed,String description) {
        var next=task(b.user,b.sheet,b.indicator,inputId);
        if (!old.key.equals(next.key) || old.days!=next.days) throw ReviewErrors.conflict("任务依据已变化，请重新核算");
        String type=old.key.sourceType(),source=old.key.sourceKey();
        long id=insert(b,fixed==null?"RESTORE":"SET",type,source,null,fixed,description,
            value(old,old.fixed,old.description),value(next,fixed,description));
        if (db.sql("UPDATE t_review_task SET adjustment_change_id=? WHERE sheet_id=? AND input_id=? AND indicator=?")
                .params(id,b.sheet,inputId,b.indicator).update()!=1) throw ReviewErrors.conflict("调整对象已变化");
        return new Receipt(Long.toString(id),Map.of("sourceType",type,"sourceKey",source,"inputId",Long.toString(inputId)));
    }

    Receipt recordEvents(Batch b,List<ReviewEventService.Change> changes) {
        Receipt main=null;
        for (var change:changes) {
            String key=change.eventKey();
            long id=insert(b,change.operation(),null,null,key,null,change.description(),change.before(),change.after());
            boolean deleted=change.after()==null || change.after().isNull();
            if (!deleted && db.sql("""
                UPDATE t_review_event SET adjustment_change_id=? WHERE sheet_id=? AND indicator=? AND event_key=?
                """).params(id,b.sheet,b.indicator,key).update()!=1) throw ReviewErrors.conflict("事项已变化");
            if (!"CLEAR_ZERO".equals(change.operation()))
                main=new Receipt(Long.toString(id),Map.of("eventKey",key,"deleted",deleted));
        }
        if (b.fromList && main==null) throw ReviewErrors.invalid("未修改任何事项");
        return main;
    }
}
