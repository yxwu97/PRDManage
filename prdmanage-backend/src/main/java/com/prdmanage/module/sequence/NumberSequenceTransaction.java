package com.prdmanage.module.sequence;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import java.util.HashSet;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
class NumberSequenceTransaction {

    private static final int RD_PROJECT_DIGITS = 4;
    private static final int LAST_RD_PROJECT_NUMBER = 9_999;
    private final JdbcClient jdbc;
    private final BusinessClock clock;

    NumberSequenceTransaction(JdbcClient jdbc, BusinessClock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AllocatedNumber allocate(SequenceKey key) {
        var entry = lock(key.name());
        if (!key.contains(entry.value())) {
            throw new ApiException(HttpStatus.CONFLICT, "OA_ARCHIVE_SEQUENCE_EXHAUSTED", "该类档案的五位顺序号已用尽");
        }
        advance(key.name(), entry.value());
        return entry;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public String nextYearlyRdProject(int year) {
        String key = SequenceKey.yearlyRdProject(year);
        jdbc.sql("""
                INSERT IGNORE INTO t_number_sequence (sequence_key, prefix, next_value, update_time)
                VALUES (:key, :prefix, 1, :now)
                """).param("key", key).param("prefix", "RD-" + year + "-").param("now", clock.utcDateTime()).update();
        var entry = lock(key);
        var occupied = new HashSet<>(jdbc.sql("""
                SELECT project_no FROM t_rd_project WHERE project_no BETWEEN :first AND :last
                """).param("first", projectNumber(entry.prefix(), entry.value()))
                .param("last", projectNumber(entry.prefix(), LAST_RD_PROJECT_NUMBER)).query(String.class).list());
        for (long value = entry.value(); value <= LAST_RD_PROJECT_NUMBER; value++) {
            String number = projectNumber(entry.prefix(), value);
            if (!occupied.contains(number)) {
                advance(key, value);
                return number;
            }
        }
        throw new ApiException(HttpStatus.CONFLICT, "RD_PROJECT_SEQUENCE_EXHAUSTED", "当年研发项目的四位顺序号已用尽");
    }

    private AllocatedNumber lock(String key) {
        return jdbc.sql("""
                SELECT prefix, next_value FROM t_number_sequence WHERE sequence_key = :key FOR UPDATE
                """).param("key", key).query((row, count) ->
                new AllocatedNumber(row.getString("prefix"), row.getLong("next_value"))).single();
    }

    private void advance(String key, long value) {
        jdbc.sql("UPDATE t_number_sequence SET next_value = :value, update_time = :now WHERE sequence_key = :key")
                .param("value", Math.addExact(value, 1L)).param("now", clock.utcDateTime())
                .param("key", key).update();
    }

    private static String projectNumber(String prefix, long value) {
        return SequenceKey.format(prefix, RD_PROJECT_DIGITS, value);
    }

    record AllocatedNumber(String prefix, long value) {
    }
}
