package com.prdmanage.module.database;

import static com.prdmanage.module.database.DatabaseTypes.*;

import com.prdmanage.common.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class DatabaseSchemaService {
    private static final String TABLES = """
            SELECT TABLE_NAME, TABLE_COMMENT, ENGINE, TABLE_COLLATION, TABLE_ROWS,
                   DATA_LENGTH, INDEX_LENGTH, DATA_FREE, CREATE_TIME
            FROM information_schema.TABLES
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE'
            """;
    private static final String TABLE_MATCH = " AND CAST(TABLE_NAME AS BINARY) = CAST(? AS BINARY)";
    private static final String COLUMNS = """
            SELECT ORDINAL_POSITION, COLUMN_NAME, COLUMN_TYPE, DATA_TYPE, IS_NULLABLE, COLUMN_KEY,
                   COLUMN_DEFAULT, EXTRA, CHARACTER_SET_NAME, COLLATION_NAME, COLUMN_COMMENT
            FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
            """ + TABLE_MATCH + " ORDER BY ORDINAL_POSITION";

    private final JdbcTemplate jdbc;
    private final DatabaseCatalog catalog;

    public DatabaseSchemaService(DataSource dataSource, DatabaseCatalog catalog) {
        this.jdbc = readTemplate(dataSource);
        this.catalog = catalog;
    }

    public TableListResult listTables(String q, String module) {
        String database = jdbc.queryForObject("SELECT DATABASE()", String.class);
        List<TableSummary> tables = allTables();
        List<String> modules = new ArrayList<>(catalog.orderedModules());
        tables.stream().map(TableSummary::module).distinct().filter(name -> !catalog.orderedModules().contains(name))
                .forEach(modules::add);
        String keyword = q == null ? "" : q.strip().toLowerCase(Locale.ROOT);
        List<TableSummary> items = tables.stream()
                .filter(table -> module == null || module.isBlank() || table.module().equals(module))
                .filter(table -> table.tableName().toLowerCase(Locale.ROOT).contains(keyword)
                        || table.description().toLowerCase(Locale.ROOT).contains(keyword))
                .toList();
        return new TableListResult(database, items.size(), List.copyOf(modules), items);
    }

    public TableSchemaDetail getTableSchema(String tableName) {
        TableMeta meta = requireTableMeta(tableName);
        String name = meta.table().tableName();
        var indexes = indexes(name);
        var constraints = constraints(name, meta.keys());
        return new TableSchemaDetail(meta.table(), meta.primaryKeyColumns(), meta.columns(), indexes, constraints);
    }

    TableMeta requireTableMeta(String tableName) {
        TableSummary table = jdbc.query(TABLES + TABLE_MATCH, this::readTable, tableName).stream()
                .filter(entry -> entry.tableName().equals(tableName))
                .findFirst().orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "数据表不存在"));
        List<KeyColumn> keys = keys(table.tableName());
        Map<String, List<String>> targets = foreignKeys(keys);
        List<ColumnDetail> columns = jdbc.query(COLUMNS,
                (rs, row) -> readColumn(rs, table.tableName(), targets), table.tableName());
        return new TableMeta(table, columns, keys);
    }

    List<TableSummary> allTables() {
        var modules = catalog.orderedModules();
        return jdbc.query(TABLES, this::readTable).stream()
                .sorted(Comparator.comparingInt((TableSummary table) -> {
                    int rank = modules.indexOf(table.module());
                    return rank < 0 ? modules.size() : rank;
                }).thenComparing(TableSummary::tableName))
                .toList();
    }

    private TableSummary readTable(ResultSet rs, int row) throws SQLException {
        String name = rs.getString("TABLE_NAME");
        Long data = rs.getObject("DATA_LENGTH", Long.class);
        Long index = rs.getObject("INDEX_LENGTH", Long.class);
        LocalDateTime created = rs.getObject("CREATE_TIME", LocalDateTime.class);
        return new TableSummary(name, catalog.tableDescription(name, rs.getString("TABLE_COMMENT")),
                catalog.moduleOf(name), rs.getString("ENGINE"), rs.getString("TABLE_COLLATION"),
                rs.getObject("TABLE_ROWS", Long.class), data, index, data == null || index == null ? null : data + index,
                rs.getObject("DATA_FREE", Long.class), created == null ? null : created.toInstant(ZoneOffset.UTC));
    }

    private ColumnDetail readColumn(ResultSet rs, String table, Map<String, List<String>> targets) throws SQLException {
        String name = rs.getString("COLUMN_NAME");
        boolean masked = catalog.isMasked(table, name);
        var refs = targets.get(name);
        return new ColumnDetail(rs.getInt("ORDINAL_POSITION"), name, rs.getString("COLUMN_TYPE"),
                rs.getString("DATA_TYPE"), "YES".equals(rs.getString("IS_NULLABLE")), rs.getString("COLUMN_KEY"),
                masked ? null : rs.getString("COLUMN_DEFAULT"), rs.getString("EXTRA"),
                rs.getString("CHARACTER_SET_NAME"), rs.getString("COLLATION_NAME"),
                catalog.columnDescription(table, name, rs.getString("COLUMN_COMMENT")),
                refs == null ? null : String.join(", ", refs), masked);
    }

    private List<KeyColumn> keys(String table) {
        return jdbc.query("""
                SELECT CONSTRAINT_NAME, COLUMN_NAME, REFERENCED_COLUMN_NAME, REFERENCED_TABLE_NAME,
                       REFERENCED_TABLE_SCHEMA, TABLE_SCHEMA
                FROM information_schema.KEY_COLUMN_USAGE WHERE TABLE_SCHEMA = DATABASE()
                """ + TABLE_MATCH + " ORDER BY CONSTRAINT_NAME, ORDINAL_POSITION", (rs, row) -> {
                    String referencedTable = rs.getString("REFERENCED_TABLE_NAME");
                    String target = null;
                    if (referencedTable != null) {
                        String schema = rs.getString("REFERENCED_TABLE_SCHEMA");
                        String prefix = schema.equals(rs.getString("TABLE_SCHEMA")) ? "" : schema + ".";
                        target = prefix + referencedTable + "." + rs.getString("REFERENCED_COLUMN_NAME");
                    }
                    return new KeyColumn(rs.getString("CONSTRAINT_NAME"), rs.getString("COLUMN_NAME"), target);
                }, table);
    }

    private static Map<String, List<String>> foreignKeys(List<KeyColumn> keys) {
        Map<String, List<String>> refs = new LinkedHashMap<>();
        keys.stream().filter(key -> key.target() != null).forEach(key ->
                refs.computeIfAbsent(key.column(), ignored -> new ArrayList<>()).add(key.target()));
        return refs;
    }

    private List<IndexDetail> indexes(String table) {
        var rows = jdbc.query("""
                SELECT INDEX_NAME, NON_UNIQUE, INDEX_TYPE, SEQ_IN_INDEX, COLUMN_NAME, COLLATION, CARDINALITY
                FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE()
                """ + TABLE_MATCH + " ORDER BY INDEX_NAME, SEQ_IN_INDEX",
                (rs, row) -> new IndexEntry(rs.getString("INDEX_NAME"), rs.getBoolean("NON_UNIQUE"),
                        rs.getString("INDEX_TYPE"), new IndexColumn(rs.getInt("SEQ_IN_INDEX"),
                        rs.getString("COLUMN_NAME"), rs.getString("COLLATION"),
                        rs.getObject("CARDINALITY", Long.class))), table);
        Map<String, List<IndexEntry>> entries = new LinkedHashMap<>();
        rows.forEach(row -> entries.computeIfAbsent(row.name(), ignored -> new ArrayList<>()).add(row));
        return entries.values().stream().map(group -> {
            var first = group.getFirst();
            return new IndexDetail(first.name(), first.nonUnique(), first.type(),
                    group.stream().map(IndexEntry::column).toList());
        }).toList();
    }

    private List<ConstraintDetail> constraints(String table, List<KeyColumn> keys) {
        return jdbc.query("""
                SELECT c.CONSTRAINT_NAME, c.CONSTRAINT_TYPE, checks.CHECK_CLAUSE
                FROM information_schema.TABLE_CONSTRAINTS c LEFT JOIN information_schema.CHECK_CONSTRAINTS checks
                  ON c.CONSTRAINT_TYPE = 'CHECK' AND checks.CONSTRAINT_SCHEMA = c.CONSTRAINT_SCHEMA
                    AND CAST(checks.CONSTRAINT_NAME AS BINARY) = CAST(c.CONSTRAINT_NAME AS BINARY)
                WHERE c.TABLE_SCHEMA = DATABASE() AND CAST(c.TABLE_NAME AS BINARY) = CAST(? AS BINARY)
                ORDER BY c.CONSTRAINT_TYPE, c.CONSTRAINT_NAME
                """, (rs, row) -> {
                    String name = rs.getString("CONSTRAINT_NAME");
                    String type = rs.getString("CONSTRAINT_TYPE");
                    String detail = switch (type) {
                        case "CHECK" -> rs.getString("CHECK_CLAUSE");
                        case "FOREIGN KEY", "PRIMARY KEY", "UNIQUE" -> String.join(", ", keys.stream()
                                .filter(key -> key.constraint().equals(name))
                                .map(key -> key.target() == null ? key.column() : key.column() + " → " + key.target())
                                .toList());
                        default -> null;
                    };
                    return new ConstraintDetail(name, type, detail);
                }, table);
    }

    static JdbcTemplate readTemplate(DataSource dataSource) {
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.setQueryTimeout(5);
        return jdbc;
    }

    record TableMeta(TableSummary table, List<ColumnDetail> columns, List<KeyColumn> keys) {
        List<String> primaryKeyColumns() {
            return keys.stream().filter(key -> "PRIMARY".equals(key.constraint())).map(KeyColumn::column).toList();
        }
    }

    private record KeyColumn(String constraint, String column, String target) {}

    private record IndexEntry(String name, boolean nonUnique, String type, IndexColumn column) {}
}
