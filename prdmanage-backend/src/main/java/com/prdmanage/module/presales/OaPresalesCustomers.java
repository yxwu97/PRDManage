package com.prdmanage.module.presales;

import com.prdmanage.module.integration.OaCustomerNames;
import com.prdmanage.module.sequence.NumberSequenceService;
import com.prdmanage.module.sequence.SequenceKey;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class OaPresalesCustomers {
    private static final Pattern SPACES = Pattern.compile("[\\p{javaWhitespace}\\p{Z}]+");
    private final JdbcClient jdbc;
    private final NumberSequenceService numbers;

    OaPresalesCustomers(JdbcClient jdbc, NumberSequenceService numbers) {
        this.jdbc = jdbc;
        this.numbers = numbers;
    }

    static String original(String name) {
        return OaCustomerNames.cleanProjectName(name);
    }

    static String key(String name) {
        return SPACES.matcher(name).replaceAll(" ").strip();
    }

    String reserve(String name) {
        return name.isEmpty() || find(key(name)) != null ? null : numbers.next(SequenceKey.CUSTOMER);
    }

    Long ensure(String name, String number) {
        if (name.isEmpty()) return null;
        String key = key(name);
        Long id = find(key);
        if (id != null) return id;
        if (number == null) throw PresalesRules.versionConflict();
        try {
            jdbc.sql("INSERT INTO t_customer (customer_no,normalized_name,original_name) VALUES (?,?,?)")
                    .params(number, key, name).update();
        } catch (DuplicateKeyException conflict) {
            id = find(key);
            if (id != null) return id;
            throw conflict;
        }
        return find(key);
    }

    private Long find(String key) {
        return jdbc.sql("SELECT id FROM t_customer WHERE normalized_name=?")
                .param(key).query(Long.class).optional().orElse(null);
    }
}
