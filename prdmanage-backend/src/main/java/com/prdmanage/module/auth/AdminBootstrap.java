package com.prdmanage.module.auth;

import com.prdmanage.common.ApiException;
import com.prdmanage.config.DatabaseMigration;
import java.io.Console;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Map;

public final class AdminBootstrap {

    private AdminBootstrap() {
    }

    public static int run(Map<String, String> environment, Console console) {
        if (console == null) {
            System.err.println("请在交互式终端运行管理员首次设密命令。");
            return 1;
        }
        try (var connection = DatabaseMigration.openOperationsConnection(environment)) {
            requireMigration(connection);
            setPassword(connection, readPasswordHash(console));
            console.printf("初始管理员密码已设置。%n");
            return 0;
        } catch (ApiException | IllegalArgumentException | IllegalStateException exception) {
            System.err.println(exception.getMessage());
        } catch (SQLException exception) {
            System.err.println("管理员首次设密失败，请核对迁移状态及独立运维账号配置。");
        }
        return 1;
    }

    private static String readPasswordHash(Console console) {
        char[] password = console.readPassword("请输入初始管理员密码: ");
        char[] confirmation = null;
        try {
            confirmation = console.readPassword("请再次输入密码: ");
            if (password == null || confirmation == null || !Arrays.equals(password, confirmation)) {
                throw new IllegalArgumentException("两次输入的密码不一致。");
            }
            return new PasswordPolicy().hash(new String(password), "initialPassword");
        } finally {
            if (password != null) Arrays.fill(password, '\0');
            if (confirmation != null) Arrays.fill(confirmation, '\0');
        }
    }

    private static void requireMigration(Connection connection) throws SQLException {
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("""
                     SELECT 1 FROM flyway_schema_history WHERE version='11' AND success=TRUE
                     """)) {
            if (!rows.next()) throw new IllegalStateException("请先迁移目标数据库至 V11。");
        }
    }

    private static void setPassword(Connection connection, String hash) throws SQLException {
        connection.setAutoCommit(false);
        try {
            long id = lockOriginalAdmin(connection);
            try (var update = connection.prepareStatement("""
                    UPDATE t_user SET password_hash=?,session_epoch=session_epoch+1,
                        version=version+1,update_time=UTC_TIMESTAMP(3) WHERE id=?
                    """)) {
                update.setString(1, hash);
                update.setLong(2, id);
                if (update.executeUpdate() != 1) throw unavailable();
            }
            try (var audit = connection.prepareStatement("""
                    INSERT INTO t_operation_log(target_type,target_id,action,create_time)
                    VALUES ('USER',?,'BOOTSTRAP_PASSWORD',UTC_TIMESTAMP(3))
                    """)) {
                audit.setLong(1, id);
                audit.executeUpdate();
            }
            connection.commit();
        } catch (SQLException | RuntimeException failure) {
            connection.rollback();
            throw failure;
        }
    }

    private static long lockOriginalAdmin(Connection connection) throws SQLException {
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("""
                     SELECT u.id,u.user_no,u.is_system_admin,u.status,
                         (u.password_hash IS NULL) AS password_unset,u.session_epoch
                     FROM t_legacy_archive_number h JOIN t_user u ON u.id=h.object_id
                     WHERE h.object_kind='PERSON' AND h.old_no='ADMIN' FOR UPDATE
                     """)) {
            if (!rows.next() || !"admin".equals(rows.getString("user_no"))
                    || !rows.getBoolean("is_system_admin") || !"ACTIVE".equals(rows.getString("status"))
                    || !rows.getBoolean("password_unset") || rows.getLong("session_epoch") != 0) {
                throw unavailable();
            }
            return rows.getLong("id");
        }
    }

    private static IllegalStateException unavailable() {
        return new IllegalStateException("初始管理员账号不可用或已经设置密码。");
    }
}
