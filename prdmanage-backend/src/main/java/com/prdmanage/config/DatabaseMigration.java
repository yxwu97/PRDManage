package com.prdmanage.config;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Map;
import org.flywaydb.core.Flyway;

public final class DatabaseMigration {

    private DatabaseMigration() {
    }

    public static void run(Map<String, String> environment) {
        var settings = operationsSettings(environment);
        try (Connection connection = settings.connect()) {
            requireSupportedVersion(connection);
        } catch (SQLException exception) {
            throw new IllegalStateException("无法通过迁移账号核对 MySQL 版本", exception);
        }
        Flyway flyway = Flyway.configure()
                .dataSource(settings.url(), settings.user(), settings.password())
                .locations("classpath:db/migration")
                .ignoreMigrationPatterns("*:future")
                .createSchemas(false)
                .cleanDisabled(true)
                .load();
        flyway.migrate();
        flyway.validate();
    }

    public static Connection openOperationsConnection(Map<String, String> environment) throws SQLException {
        return operationsSettings(environment).connect();
    }

    private static OperationsSettings operationsSettings(Map<String, String> environment) {
        String user = environment.getOrDefault("PRD_MIGRATION_USER", "prdmanage_migration");
        String password = environment.get("PRD_MIGRATION_PASSWORD");
        if (user.isBlank() || user.equals(environment.getOrDefault("PRD_DB_USER", "prdmanage_app"))
                || password == null || password.isBlank()) {
            throw new IllegalArgumentException("请配置独立的迁移账号与密码");
        }
        String url = environment.getOrDefault("PRD_JDBC_URL", defaultUrl(environment));
        return new OperationsSettings(url, user, password);
    }

    private static String defaultUrl(Map<String, String> environment) {
        String host = environment.getOrDefault("PRD_DB_HOST", "127.0.0.1");
        String port = environment.getOrDefault("PRD_DB_PORT", "13327");
        String database = environment.getOrDefault("PRD_DB_NAME", "prdmanage");
        return "jdbc:mysql://%s:%s/%s?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"
                .formatted(host, port, database);
    }

    private static void requireSupportedVersion(Connection connection) throws SQLException {
        String version = connection.getMetaData().getDatabaseProductVersion();
        var release = java.util.regex.Pattern.compile("^8\\.0\\.(\\d+)(?:\\D.*)?$").matcher(version);
        if (!release.matches() || Integer.parseInt(release.group(1)) < 16) {
            throw new IllegalStateException("PRDManage 要求 MySQL 8.0.16 或更高的 8.0 小版本");
        }
    }

    private record OperationsSettings(String url, String user, String password) {
        Connection connect() throws SQLException {
            return DriverManager.getConnection(url, user, password);
        }
    }
}
