package com.prdmanage.module.performance.review;

import java.time.LocalDate;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ReviewPeriodMapper {
    private static final String PERIOD = """
            SELECT month,state,cutoff_date,rule_version,source_watermarks,revision,version
            FROM t_review_period WHERE month=:month
            """;
    private static final String CUTOVER = """
            SELECT activation_month,archive_batch,state,rule_version,check_summary,version,expected_from_month,scoring_from_month
            FROM t_review_cutover WHERE id=1
            """;
    private final JdbcClient jdbc;

    public ReviewPeriodMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Cutover cutover() {
        return jdbc.sql(CUTOVER).query(Cutover.class).single();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Cutover lockCutover() {
        return jdbc.sql(CUTOVER + " FOR UPDATE").query(Cutover.class).single();
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public boolean initializeExpectedMonth(LocalDate month) {
        return jdbc.sql("""
            UPDATE t_review_cutover SET expected_from_month=?,version=version+1,update_time=UTC_TIMESTAMP(3)
            WHERE id=1 AND expected_from_month IS NULL
            """).param(month).update()==1;
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public boolean initializeScoringMonth(LocalDate month) {
        return jdbc.sql("""
            UPDATE t_review_cutover SET scoring_from_month=?,version=version+1,update_time=UTC_TIMESTAMP(3)
            WHERE id=1 AND scoring_from_month IS NULL
            """).param(month).update()==1;
    }

    public Optional<Period> find(LocalDate month) {
        return period(PERIOD, month);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Period> lock(LocalDate month) {
        return period(PERIOD + " FOR UPDATE", month);
    }

    private Optional<Period> period(String query, LocalDate month) {
        if (month == null || month.getDayOfMonth() != 1) {
            throw new IllegalArgumentException("绩效期间按月首日读取");
        }
        return jdbc.sql(query).param("month", month).query(Period.class).optional();
    }

    public record Period(LocalDate month, String state, LocalDate cutoffDate, String ruleVersion,
                         String sourceWatermarks, long revision, long version) {}

    public record Cutover(LocalDate activationMonth, String archiveBatch, String state, String ruleVersion,
                          String checkSummary, long version,LocalDate expectedFromMonth,LocalDate scoringFromMonth) {
        public boolean active() {
            return "ACTIVE".equals(state);
        }
    }
}
