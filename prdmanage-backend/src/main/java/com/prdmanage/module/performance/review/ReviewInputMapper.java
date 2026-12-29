package com.prdmanage.module.performance.review;

import com.prdmanage.module.performance.review.ReviewTaskSelection.Task;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewInputMapper {
    private final JdbcTemplate db;
    public ReviewInputMapper(JdbcTemplate db) { this.db=db; }

    public Map<Task,Long> save(LocalDate month,long revision,List<Task> tasks) {
        var ids=new LinkedHashMap<Task,Long>();
        var inputs=new ArrayList<Object[]>();
        var index=new HashMap<List<String>,Task>();
        for (var t:tasks) {
            index.put(List.of(t.sourceType(),t.sourceKey()),t);
            inputs.add(new Object[]{month,revision,t.sourceType(),t.sourceKey(),t.factId(),t.sourceVersion(),
                t.state(),t.plannedOn(),t.completedOn(),t.overdueDays(),t.reason(),t.label(),t.businessNo()});
        }
        db.batchUpdate("""
            INSERT INTO t_review_input(month,revision,source_type,source_key,fact_id,source_version,
                state,planned_on,completed_on,overdue_days,reason,label,business_no) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,inputs);
        List<Object[]> links=new ArrayList<>();
        db.query("""
            SELECT id,source_type,source_key FROM t_review_input WHERE month=? AND revision=? ORDER BY id
            """,rs->{
                var t=index.get(List.of(rs.getString(2),rs.getString(3)));
                ids.put(t,rs.getLong(1));
                for (long user:t.owners()) links.add(new Object[]{rs.getLong(1),user});
            },month,revision);
        db.batchUpdate("INSERT INTO t_review_owner(input_id,user_id) VALUES (?,?)",links);
        return ids;
    }
}
