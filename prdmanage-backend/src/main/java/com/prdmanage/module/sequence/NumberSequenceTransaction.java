package com.prdmanage.module.sequence;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
class NumberSequenceTransaction {

    private final JdbcClient jdbc;
    private final BusinessClock clock;

    NumberSequenceTransaction(JdbcClient jdbc, BusinessClock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AllocatedNumber allocate(SequenceKey key) {
        var entry = jdbc.sql("""
                SELECT prefix, next_value FROM t_number_sequence WHERE sequence_key = :key FOR UPDATE
                """).param("key", key.name()).query((row, count) ->
                        new AllocatedNumber(row.getString("prefix"), row.getLong("next_value"))).single();
        if (!key.contains(entry.value())) {
            throw new ApiException(HttpStatus.CONFLICT, "OA_ARCHIVE_SEQUENCE_EXHAUSTED", "该类档案的五位顺序号已用尽");
        }
        jdbc.sql("UPDATE t_number_sequence SET next_value = :value, update_time = :now WHERE sequence_key = :key")
                .param("value", Math.addExact(entry.value(), 1L)).param("now", clock.utcDateTime())
                .param("key", key.name()).update();
        return entry;
    }

    record AllocatedNumber(String prefix, long value) {
    }
}
