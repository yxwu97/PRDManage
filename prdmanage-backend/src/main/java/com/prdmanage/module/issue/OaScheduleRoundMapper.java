package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.OaScheduleTypes.*;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.PageResult;
import java.time.*;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class OaScheduleRoundMapper {
    private final JdbcClient db;
    private static final String SELECT="""
        SELECT id AS round_id,business_date,planned_at,started_at,finished_at,'SCHEDULED' AS `trigger`,
            schedule_version,state,reason_code FROM t_oa_schedule_round
        """;
    OaScheduleRoundMapper(JdbcClient db) { this.db=db; }

    boolean claimed(LocalDate date) {
        return db.sql("SELECT id FROM t_oa_schedule_round WHERE business_date=?").param(date)
                .query(Long.class).optional().isPresent();
    }

    long create(LocalDate date,LocalDateTime due,Plan plan,LocalDateTime now,boolean missed) {
        var key=new GeneratedKeyHolder();
        db.sql("""
            INSERT INTO t_oa_schedule_round (business_date,planned_at,schedule_version,authorized_by,
                started_at,finished_at,state,reason_code) VALUES(?,?,?,?,?,?,?,?)
            """).params(date,due,plan.version(),plan.authorizedBy(),missed?null:now,missed?now:null,
                missed?"MISSED":"RUNNING",missed?"MISSED":null).update(key,"id");
        return key.getKey().longValue();
    }

    Round last() {
        return db.sql(SELECT+" ORDER BY business_date DESC LIMIT 1").query(Round.class).optional().orElse(null);
    }

    Round get(long id) {
        return db.sql(SELECT+" WHERE id=?").param(id).query(Round.class).optional().orElseThrow(()->
                new ApiException(HttpStatus.NOT_FOUND,"OA_ROUND_NOT_FOUND","每日同步轮次不存在"));
    }

    PageResult<Round> list(int page,int size) {
        if (page<1 || !List.of(10,20,50,100).contains(size)) throw invalid("分页参数无效");
        int count=db.sql("SELECT COUNT(*) FROM t_oa_schedule_round").query(Integer.class).single();
        return new PageResult<>(db.sql(SELECT+" ORDER BY business_date DESC LIMIT ? OFFSET ?")
                .params(size,(long)(page-1)*size).query(Round.class).list(),count,page,size);
    }

    static void summarize(JdbcClient db,long round,LocalDateTime now) {
        var states=db.sql("SELECT state FROM t_oa_schedule_item WHERE round_id=? FOR UPDATE")
                .param(round).query(String.class).list();
        if (states.size()!=FLOWS.size() || states.contains("RUNNING") || states.contains("PENDING")) return;
        String result=states.stream().allMatch("SUCCEEDED"::equals)?"SUCCEEDED":
                states.stream().allMatch("SKIPPED"::equals)?"SKIPPED":
                states.contains("SUCCEEDED")||states.contains("PARTIAL_FAILED")?"PARTIAL":"FAILED";
        db.sql("UPDATE t_oa_schedule_round SET state=?,finished_at=?,reason_code=? WHERE id=? AND state='RUNNING'")
                .params(result,now,result.equals("SUCCEEDED")?null:result,round).update();
    }
}
