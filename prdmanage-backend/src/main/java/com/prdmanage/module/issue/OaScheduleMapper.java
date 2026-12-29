package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.OaScheduleTypes.*;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.common.*;
import com.prdmanage.module.system.OperationAudit;
import java.time.LocalDateTime;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class OaScheduleMapper {
    private final JdbcClient db;
    private final OperationAudit audit;

    OaScheduleMapper(JdbcClient db,OperationAudit audit) {
        this.db=db;
        this.audit=audit;
    }

    Plan read(boolean lock) {
        return db.sql("SELECT enabled,daily_time,next_due_at,version,authorized_by,updated_at FROM t_oa_schedule WHERE id=1"
                +(lock?" FOR UPDATE":"")).query(Plan.class).single();
    }

    CurrentUser admin(long id) {
        return db.sql("""
            SELECT id,user_no,display_name,is_system_admin AS system_admin FROM t_user
            WHERE id=? AND status='ACTIVE' AND is_system_admin=1 FOR SHARE
            """).param(id).query(CurrentUser.class).optional().orElse(null);
    }

    void advance(LocalDateTime next) {
        db.sql("UPDATE t_oa_schedule SET next_due_at=? WHERE id=1").param(next).update();
    }

    void save(CurrentUser actor,Plan old,Command command,LocalDateTime next,LocalDateTime now) {
        if (admin(actor.id())==null) throw new ApiException(HttpStatus.FORBIDDEN,"FORBIDDEN","配置权限已失效");
        int changed=db.sql("""
            UPDATE t_oa_schedule SET enabled=?,daily_time=?,next_due_at=?,authorized_by=?,version=version+1,updated_at=?
            WHERE id=1 AND version=?
            """).params(command.enabled(),command.time(),next,actor.id(),now,command.version()).update();
        if (changed!=1) throw new ApiException(HttpStatus.CONFLICT,"VERSION_CONFLICT","每日计划已更新，请重新读取后确认");
        audit.record(actor.id(),"OA_SCHEDULE",1,"UPDATE",JsonNodeFactory.instance.objectNode()
            .put("oldEnabled",old.enabled()).put("enabled",command.enabled())
            .put("oldTime",old.dailyTime()==null?null:old.dailyTime().toString())
            .put("dailyTime",command.time()==null?null:command.time().toString()));
    }
}
