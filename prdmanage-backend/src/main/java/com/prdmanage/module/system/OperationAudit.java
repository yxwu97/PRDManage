package com.prdmanage.module.system;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.RequestIds;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Service
public class OperationAudit {

    private final JdbcClient jdbc;
    private final BusinessClock clock;

    public OperationAudit(JdbcClient jdbc, BusinessClock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(Long actorId, String targetType, long targetId, String action) {
        record(actorId, targetType, targetId, action, null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(Long actorId, String targetType, long targetId, String action, JsonNode changeSummary) {
        String requestId = RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes request
                ? RequestIds.get(request.getRequest()) : null;
        jdbc.sql("""
                INSERT INTO t_operation_log(actor_id,target_type,target_id,action,request_id,create_time,change_summary)
                VALUES (:actorId,:targetType,:targetId,:action,:requestId,:now,:summary)
                """).param("actorId", actorId).param("targetType", targetType).param("targetId", targetId)
                .param("action", action).param("requestId", requestId).param("now", clock.utcDateTime())
                .param("summary", changeSummary == null ? null : changeSummary.toString()).update();
    }
}
