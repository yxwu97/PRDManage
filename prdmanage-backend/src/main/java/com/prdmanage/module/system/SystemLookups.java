package com.prdmanage.module.system;

import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class SystemLookups {

    private final JdbcClient jdbc;

    public SystemLookups(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<SystemDtos.UserOption> activeUser(long userId) {
        return jdbc.sql("""
                SELECT u.id AS user_id,u.display_name,u.user_no,d.name AS department_name,u.status
                  FROM t_user u JOIN t_department d ON d.id=u.department_id
                WHERE u.id=:userId AND u.status='ACTIVE'
                """).param("userId", userId).query(SystemDtos.UserOption.class).optional();
    }

    public void requireActiveUser(long userId, String field) {
        if (activeUser(userId).isEmpty()) {
            throw SystemChecks.field(field, "请选择有效的启用人员");
        }
    }

    public void requireActiveDictionaryItem(long itemId, String dictionaryCode, String field) {
        boolean valid = jdbc.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM t_dictionary_item i JOIN t_dictionary d ON d.id=i.dictionary_id
                    WHERE i.id=:itemId AND d.dict_code=:code AND d.status='ACTIVE' AND i.status='ACTIVE'
                )
                """).param("itemId", itemId).param("code", dictionaryCode).query(Boolean.class).single();
        if (!valid) {
            throw SystemChecks.field(field, "请选择该字典中的启用项");
        }
    }
}
