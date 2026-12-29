package com.prdmanage.module.performance.review;

import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewRequestMapper {
    private final JdbcClient db;

    public ReviewRequestMapper(JdbcClient db) { this.db = db; }

    public Map<String,Object> lock(long actorId,String action,String target,String requestId,String digest) {
        db.sql("""
            INSERT INTO t_review_write_request(actor_id,action,target_key,request_id,payload_digest,state)
            VALUES (?,?,?,?,?,'PROCESSING') ON DUPLICATE KEY UPDATE id=id
            """).params(actorId,action,target,requestId,digest).update();
        return db.sql("""
            SELECT id,payload_digest,state,result_ref FROM t_review_write_request
            WHERE actor_id=? AND action=? AND target_key=? AND request_id=? FOR UPDATE
            """).params(actorId,action,target,requestId).query().singleRow();
    }

    public void succeed(long id,String result) {
        db.sql("UPDATE t_review_write_request SET state='SUCCEEDED',result_ref=? WHERE id=?")
            .params(result,id).update();
    }
}
