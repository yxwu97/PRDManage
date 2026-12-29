package com.prdmanage.module.performance.review;

import com.prdmanage.common.BusinessClock;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(propagation=Propagation.MANDATORY)
public class ReviewRosterHistoryMapper {
    private final JdbcClient db;
    private final BusinessClock clock;

    public ReviewRosterHistoryMapper(JdbcClient db, BusinessClock clock) {
        this.db=db;
        this.clock=clock;
    }

    // Called under the t_user row lock, before an edit. Never replace a prior monthly basis.
    public void beforeChange(long id) {
        var month=clock.businessDate().withDayOfMonth(1);
        db.sql("""
            INSERT INTO t_review_roster_history(user_id,effective_month,department_id,display_name,
                employment_status,hire_date,departure_date,is_system_admin,verified,observed_at)
            SELECT u.id,?,u.department_id,u.display_name,u.employment_status,u.hire_date,u.departure_date,
                u.is_system_admin,u.update_time < ?,? FROM t_user u
            LEFT JOIN t_review_roster_history h ON h.user_id=u.id
            WHERE u.id=? AND h.user_id IS NULL
            """).params(month,ReviewOaFactMapper.limit(month.minusDays(1)),clock.utcDateTime(),id).update();
    }

    // Multiple edits during a month only replace the pending next-month profile.
    public void nextMonth(long id) {
        db.sql("""
            INSERT INTO t_review_roster_history(user_id,effective_month,department_id,display_name,
                employment_status,hire_date,departure_date,is_system_admin,verified,observed_at)
            SELECT u.id,?,u.department_id,u.display_name,u.employment_status,u.hire_date,u.departure_date,
                u.is_system_admin,TRUE,? FROM t_user u WHERE u.id=?
            ON DUPLICATE KEY UPDATE department_id=u.department_id,display_name=u.display_name,
                employment_status=u.employment_status,hire_date=u.hire_date,departure_date=u.departure_date,
                is_system_admin=u.is_system_admin,verified=TRUE,observed_at=VALUES(observed_at)
            """).params(clock.businessDate().withDayOfMonth(1).plusMonths(1),clock.utcDateTime(),id).update();
    }
}
