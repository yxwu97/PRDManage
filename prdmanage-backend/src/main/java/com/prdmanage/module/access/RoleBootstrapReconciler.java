package com.prdmanage.module.access;

import com.prdmanage.common.BusinessClock;
import java.time.LocalDateTime;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class RoleBootstrapReconciler implements ApplicationRunner {

    private final JdbcClient jdbc;
    private final BusinessClock clock;

    RoleBootstrapReconciler(JdbcClient jdbc, BusinessClock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (args.containsOption("review-cutover")) return;
        alignAdmin(clock.utcDateTime());
        assignMissingCollaborators(clock.utcDateTime());
    }

    private void alignAdmin(LocalDateTime now) {
        jdbc.sql("""
                INSERT INTO t_user_role (user_id,role_id,create_time)
                SELECT u.id,r.id,:now FROM t_user u CROSS JOIN t_role r
                WHERE r.role_code='SYS_ADMIN' AND u.is_system_admin=TRUE
                  AND NOT EXISTS(SELECT 1 FROM t_user_role ur WHERE ur.user_id=u.id AND ur.role_id=r.id)
                """).param("now", now).update();
        jdbc.sql("""
                DELETE ur FROM t_user_role ur JOIN t_role r ON r.id=ur.role_id JOIN t_user u ON u.id=ur.user_id
                WHERE r.role_code='SYS_ADMIN' AND u.is_system_admin=FALSE
                """).update();
    }

    private void assignMissingCollaborators(LocalDateTime now) {
        jdbc.sql("""
                INSERT INTO t_user_role (user_id,role_id,create_time)
                SELECT u.id,r.id,:now FROM t_user u CROSS JOIN t_role r
                WHERE r.role_code='COLLABORATOR' AND u.is_system_admin=FALSE
                  AND NOT EXISTS(SELECT 1 FROM t_user_role ur WHERE ur.user_id=u.id)
                  AND NOT EXISTS(SELECT 1 FROM t_department_role dr WHERE dr.department_id=u.department_id)
                  AND NOT EXISTS(SELECT 1 FROM t_operation_log l WHERE l.target_type='USER' AND l.target_id=u.id
                      AND l.action IN ('CREATE_USER_ROLES','UPDATE_USER_ROLES'))
                """).param("now", now).update();
    }
}
