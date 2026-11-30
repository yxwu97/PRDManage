package com.prdmanage.module.database;

import static com.prdmanage.module.database.DatabaseTypes.*;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class DatabaseStatusService {
    private static final String VARIABLES = """
            SHOW GLOBAL VARIABLES WHERE Variable_name IN
              ('max_connections', 'slow_query_log', 'long_query_time', 'innodb_buffer_pool_size',
               'character_set_server', 'collation_server')
            """;
    private static final String STATUS = """
            SHOW GLOBAL STATUS WHERE Variable_name IN
              ('Uptime', 'Threads_connected', 'Threads_running', 'Threads_created', 'Max_used_connections',
               'Aborted_connects', 'Aborted_clients', 'Questions', 'Com_select', 'Com_insert', 'Com_update',
               'Com_delete', 'Com_commit', 'Com_rollback', 'Slow_queries', 'Innodb_buffer_pool_pages_total',
               'Innodb_buffer_pool_pages_free', 'Innodb_buffer_pool_pages_data', 'Innodb_buffer_pool_read_requests',
               'Innodb_buffer_pool_reads', 'Innodb_row_lock_waits', 'Innodb_row_lock_time')
            """;

    private final DataSource dataSource;
    private final DatabaseSchemaService schema;
    private final JdbcTemplate jdbc;

    public DatabaseStatusService(DataSource dataSource, DatabaseSchemaService schema) {
        this.dataSource = dataSource;
        this.schema = schema;
        this.jdbc = DatabaseSchemaService.readTemplate(dataSource);
    }

    public DatabaseStatusSnapshot getStatus() {
        Instance instance = jdbc.queryForObject("SELECT VERSION(), DATABASE(), UTC_TIMESTAMP(3)",
                (rs, row) -> new Instance(rs.getString(1), rs.getString(2),
                        rs.getObject(3, LocalDateTime.class).toInstant(ZoneOffset.UTC)));
        Values variables = show(VARIABLES);
        Values status = show(STATUS);
        return new DatabaseStatusSnapshot(instance.capturedAt(), instance.database(), instance.version(),
                variables.text("character_set_server"), variables.text("collation_server"), status.number("Uptime"),
                connectionMetrics(variables, status), connectionPool(), workloadMetrics(variables, status),
                innodbMetrics(variables, status), storageSummary(schema.allTables()));
    }

    private Values show(String sql) {
        Map<String, String> values = jdbc.query(sql, rs -> {
            Map<String, String> result = new HashMap<>();
            while (rs.next()) result.put(rs.getString(1).toLowerCase(Locale.ROOT), rs.getString(2));
            return result;
        });
        return new Values(values);
    }

    static ConnectionMetrics connectionMetrics(Values variables, Values status) {
        Long max = variables.number("max_connections");
        Long connected = status.number("Threads_connected");
        Double usage = positive(max) && connected != null ? percent((double) connected / max) : null;
        return new ConnectionMetrics(max, connected, status.number("Threads_running"), status.number("Threads_created"),
                status.number("Max_used_connections"), status.number("Aborted_connects"),
                status.number("Aborted_clients"), usage);
    }

    private static WorkloadMetrics workloadMetrics(Values variables, Values status) {
        return new WorkloadMetrics(status.number("Questions"), status.number("Com_select"), status.number("Com_insert"),
                status.number("Com_update"), status.number("Com_delete"), status.number("Com_commit"),
                status.number("Com_rollback"), variables.enabled("slow_query_log"), variables.decimal("long_query_time"),
                status.number("Slow_queries"));
    }

    static InnoDbMetrics innodbMetrics(Values variables, Values status) {
        Long total = status.number("Innodb_buffer_pool_pages_total");
        Long free = status.number("Innodb_buffer_pool_pages_free");
        Long requests = status.number("Innodb_buffer_pool_read_requests");
        Long reads = status.number("Innodb_buffer_pool_reads");
        Double usage = positive(total) && free != null ? percent(((double) total - free) / total) : null;
        Double hitRatio = positive(requests) && reads != null ? percent(Math.max(0, 1 - (double) reads / requests)) : null;
        return new InnoDbMetrics(variables.number("innodb_buffer_pool_size"), total,
                status.number("Innodb_buffer_pool_pages_data"), free, usage, requests, reads, hitRatio,
                status.number("Innodb_row_lock_waits"), status.number("Innodb_row_lock_time"));
    }

    private ConnectionPoolMetrics connectionPool() {
        HikariDataSource pool = hikari();
        if (pool == null) return new ConnectionPoolMetrics(false, null, null, null, null, null, null, null);
        var metrics = pool.getHikariPoolMXBean();
        return new ConnectionPoolMetrics(metrics != null, pool.getPoolName(), (long) pool.getMaximumPoolSize(),
                (long) pool.getMinimumIdle(), metrics == null ? null : (long) metrics.getActiveConnections(),
                metrics == null ? null : (long) metrics.getIdleConnections(),
                metrics == null ? null : (long) metrics.getTotalConnections(),
                metrics == null ? null : (long) metrics.getThreadsAwaitingConnection());
    }

    private HikariDataSource hikari() {
        if (dataSource instanceof HikariDataSource pool) return pool;
        try {
            return dataSource.isWrapperFor(HikariDataSource.class) ? dataSource.unwrap(HikariDataSource.class) : null;
        } catch (SQLException ignored) {
            return null;
        }
    }

    private static StorageSummary storageSummary(List<TableSummary> tables) {
        return new StorageSummary(tables.size(), sum(tables, TableSummary::estimatedRows),
                sum(tables, TableSummary::dataBytes), sum(tables, TableSummary::indexBytes),
                sum(tables, TableSummary::totalBytes), sum(tables, TableSummary::dataFreeBytes), tables);
    }

    private static Long sum(List<TableSummary> tables, Function<TableSummary, Long> field) {
        long total = 0;
        for (var table : tables) {
            Long value = field.apply(table);
            if (value == null) return null;
            total += value;
        }
        return total;
    }

    private static boolean positive(Long quantity) {
        return quantity != null && quantity > 0;
    }

    private static double percent(double ratio) {
        return Math.round(ratio * 10_000.0) / 100.0;
    }

    private record Instance(String version, String database, Instant capturedAt) {}

    record Values(Map<String, String> entries) {
        String text(String name) {
            return entries.get(name.toLowerCase(Locale.ROOT));
        }

        Long number(String name) {
            String value = text(name);
            if (value == null) return null;
            try {
                return Long.valueOf(value);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }

        Double decimal(String name) {
            String value = text(name);
            if (value == null) return null;
            try {
                double parsed = Double.parseDouble(value);
                return Double.isFinite(parsed) ? parsed : null;
            } catch (NumberFormatException ignored) {
                return null;
            }
        }

        Boolean enabled(String name) {
            String value = text(name);
            if (value == null) return null;
            return switch (value.toUpperCase(Locale.ROOT)) {
                case "ON", "1" -> true;
                case "OFF", "0" -> false;
                default -> null;
            };
        }
    }
}
