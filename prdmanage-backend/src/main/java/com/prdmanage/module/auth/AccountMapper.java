package com.prdmanage.module.auth;

import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class AccountMapper {

    private static final String ACCOUNT = """
            SELECT id,user_no,display_name,is_system_admin AS system_admin,status,password_hash,session_epoch
            FROM t_user
            """;
    private final JdbcClient jdbc;

    AccountMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Account> findByNumber(String number) {
        return jdbc.sql(ACCOUNT + "WHERE user_no IN (:number,UPPER(:number))").param("number", number).query(Account.class).optional();
    }

    Optional<Account> findById(long id) {
        return jdbc.sql(ACCOUNT + "WHERE id=:id").param("id", id).query(Account.class).optional();
    }

    Optional<Account> lock(long id) {
        return jdbc.sql(ACCOUNT + "WHERE id=:id FOR UPDATE").param("id", id).query(Account.class).optional();
    }

    void changePassword(long id, String passwordHash, LocalDateTime now) {
        jdbc.sql("""
                UPDATE t_user SET password_hash=:passwordHash,status='ACTIVE',session_epoch=session_epoch+1,
                    version=version+1,update_time=:now WHERE id=:id
                """).param("id", id).param("passwordHash", passwordHash).param("now", now).update();
    }
}
