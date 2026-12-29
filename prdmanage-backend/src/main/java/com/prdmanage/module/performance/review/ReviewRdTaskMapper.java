package com.prdmanage.module.performance.review;

import com.prdmanage.common.BusinessClock;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewRdTaskMapper {
    private final JdbcClient db;

    public ReviewRdTaskMapper(JdbcClient db) { this.db = db; }

    public List<ReviewTaskSelection.Task> load(LocalDate cutoff) {
        return load(cutoff,false);
    }

    List<ReviewTaskSelection.Task> load(LocalDate cutoff, boolean includeMissingPlan) {
        var limit = cutoff.plusDays(1).atStartOfDay(BusinessClock.BUSINESS_ZONE)
                .withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        return db.sql("""
                SELECT t.id,t.task_no,t.version,t.name,t.status,t.planned_end_date,t.actual_end_date,p.user_id
                FROM t_rd_task t LEFT JOIN t_rd_task_participant p ON t.id=p.task_id AND p.role='OWNER'
                WHERE t.create_time < ? AND t.status IN ('NOT_STARTED','IN_PROGRESS','ON_HOLD','COMPLETED')
                ORDER BY t.id,p.user_id
                """).param(limit).query(rs -> {
            List<ReviewTaskSelection.Task> result = new ArrayList<>();
            boolean more = rs.next();
            while (more) {
                long id = rs.getLong("id");
                String number = rs.getString("task_no");
                String version = rs.getString("version"), label = rs.getString("name");
                String quality = "COMPLETED".equals(rs.getString("status")) ? "DONE" : "WORKING";
                var planned = rs.getObject("planned_end_date", LocalDate.class);
                var actual = rs.getObject("actual_end_date", LocalDate.class);
                var owners = new LinkedHashSet<Long>();
                do {
                    Long owner = rs.getObject("user_id", Long.class);
                    if (owner != null) owners.add(owner);
                    more = rs.next();
                } while (more && rs.getLong("id") == id);
                result.add(ReviewTaskSelection.classify("RD_TASK",Long.toString(id),null,version,label,
                        planned,actual,quality,owners,cutoff,false,false,includeMissingPlan).numbered(number));
            }
            return result;
        });
    }
}
