package com.prdmanage.module.database;

import static com.prdmanage.module.database.DatabaseTypes.*;

import com.prdmanage.common.ApiException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DatabaseRowQueryService {
    private static final int TEXT_LIMIT = 4000;
    private static final int BINARY_PREVIEW = 32;
    private static final Set<Integer> PAGE_SIZES = Set.of(10, 20, 50, 100);
    private static final Set<String> LARGE_TEXT = Set.of("tinytext", "text", "mediumtext", "longtext", "json");
    private static final Set<String> BLOBS = Set.of("tinyblob", "blob", "mediumblob", "longblob");
    private static final String MASK = "[已屏蔽]";

    private final DatabaseSchemaService schema;
    private final JdbcTemplate jdbc;

    public DatabaseRowQueryService(DataSource dataSource, DatabaseSchemaService schema) {
        this.schema = schema;
        this.jdbc = DatabaseSchemaService.readTemplate(dataSource);
    }

    @Transactional(readOnly = true, timeout = 5)
    public TableRowPage listTableRows(String tableName, RowQuery query) {
        var meta = schema.requireTableMeta(tableName);
        int pageNum = query.pageNum() == null ? 1 : query.pageNum();
        int pageSize = query.pageSize() == null ? 10 : query.pageSize();
        if (pageNum < 1) throw invalid("pageNum", "页码必须大于 0");
        if (!PAGE_SIZES.contains(pageSize)) throw invalid("pageSize", "每页条数须为 10、20、50 或 100");
        Filter filter = filter(meta, query);
        SortDir direction = parseOption(SortDir.class, query.sortDir(), "sortDir", SortDir.ASC);
        String order = orderBy(meta, query.sortBy(), direction);
        try {
            return loadPage(meta, query.sortBy(), direction, pageNum, pageSize, filter, order);
        } catch (QueryTimeoutException failure) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "RETRYABLE_TRANSACTION_ERROR",
                    "数据查询超时，请缩小筛选范围后重试");
        }
    }

    private TableRowPage loadPage(DatabaseSchemaService.TableMeta meta, String sortBy, SortDir direction,
                                 int pageNum, int pageSize, Filter filter, String order) {
        String source = " FROM " + quote(meta.table().tableName()) + filter.sql();
        long total = jdbc.queryForObject("SELECT COUNT(*)" + source, Long.class, filter.args().toArray());
        List<ColumnDetail> columns = meta.columns();
        List<RowColumn> fields = columns.stream().map(column -> new RowColumn(column.columnName(), column.columnType(),
                category(column), column.description(), meta.primaryKeyColumns().contains(column.columnName()),
                column.masked())).toList();
        long offset = ((long) pageNum - 1) * pageSize;
        List<RowItem> rows = List.of();
        if (offset < total) {
            String projection = columns.stream().map(DatabaseRowQueryService::project).collect(Collectors.joining(", "));
            List<Object> args = new ArrayList<>(filter.args());
            args.add(pageSize);
            args.add(offset);
            rows = jdbc.query("SELECT " + projection + source + order + " LIMIT ? OFFSET ?",
                    (rs, row) -> readRow(rs, columns), args.toArray());
        }
        return new TableRowPage(meta.table().tableName(), meta.table().description(), pageNum, pageSize, total,
                sortBy, direction, fields, rows);
    }

    private static Filter filter(DatabaseSchemaService.TableMeta meta, RowQuery query) {
        FilterOp op = parseOption(FilterOp.class, query.filterOp(), "filterOp", null);
        if (query.filterColumn() == null && op == null && query.filterValue() == null) {
            return new Filter("", List.of());
        }
        ColumnDetail column = requireVisibleColumn(meta, query.filterColumn(), "filterColumn");
        if (op == null) throw invalid("filterOp", "请选择筛选条件");
        String identifier = quote(column.columnName());
        return switch (op) {
            case IS_NULL -> new Filter(" WHERE " + identifier + " IS NULL", List.of());
            case IS_NOT_NULL -> new Filter(" WHERE " + identifier + " IS NOT NULL", List.of());
            case EQ, CONTAINS -> valueFilter(meta.table().tableName(), column, identifier, op, query.filterValue());
        };
    }

    private static Filter valueFilter(String table, ColumnDetail column, String identifier, FilterOp op, String value) {
        if (value == null) throw invalid("filterValue", "请输入筛选值");
        DataCategory category = category(column);
        boolean storageKey = "t_file".equals(table) && "storage_key".equals(column.columnName());
        if (category == DataCategory.BINARY && !storageKey) {
            throw invalid("filterOp", "此二进制字段仅支持为空或非空");
        }
        if (category == DataCategory.JSON) identifier = "CAST(" + identifier + " AS CHAR CHARACTER SET utf8mb4)";
        String parameter = storageKey ? "CAST(? AS BINARY)" : "?";
        if (op == FilterOp.CONTAINS) {
            String escaped = value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
            return new Filter(" WHERE " + identifier + " LIKE " + parameter + " ESCAPE '!'",
                    List.of("%" + escaped + "%"));
        }
        return new Filter(" WHERE " + identifier + " = " + parameter, List.of(equalValue(category, value)));
    }

    private static Object equalValue(DataCategory category, String value) {
        try {
            return switch (category) {
                case INTEGER -> {
                    if (!value.matches("[+-]?[0-9]+")) throw invalid("filterValue", "请输入整数");
                    yield new BigDecimal(value);
                }
                case DECIMAL -> {
                    if (!value.matches("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)")) {
                        throw invalid("filterValue", "请输入十进制数值");
                    }
                    yield new BigDecimal(value);
                }
                case BOOLEAN -> switch (value.toLowerCase(Locale.ROOT)) {
                    case "true", "1" -> 1;
                    case "false", "0" -> 0;
                    default -> throw invalid("filterValue", "请输入 true、false、1 或 0");
                };
                case DATE -> {
                    if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
                        throw invalid("filterValue", "请输入 YYYY-MM-DD 格式的日期");
                    }
                    yield LocalDate.parse(value);
                }
                case DATETIME -> parseDateTime(value);
                default -> value;
            };
        } catch (DateTimeParseException failure) {
            throw invalid("filterValue", "请输入有效的日期或 UTC 时间");
        }
    }

    private static LocalDateTime parseDateTime(String value) {
        String iso = value.replace(' ', 'T');
        if (iso.endsWith("Z")) iso = iso.substring(0, iso.length() - 1);
        return LocalDateTime.parse(iso);
    }

    private static String orderBy(DatabaseSchemaService.TableMeta meta, String sortBy, SortDir direction) {
        List<String> terms = new ArrayList<>();
        if (sortBy != null) {
            ColumnDetail ordered = requireVisibleColumn(meta, sortBy, "sortBy");
            terms.add(quote(ordered.columnName()) + " " + direction.name());
        }
        List<String> tieBreakers = meta.primaryKeyColumns();
        if (tieBreakers.isEmpty()) {
            tieBreakers = meta.columns().stream().filter(column -> !column.masked() && !large(column))
                    .map(ColumnDetail::columnName).toList();
        }
        Set<String> masked = meta.columns().stream().filter(ColumnDetail::masked).map(ColumnDetail::columnName)
                .collect(Collectors.toSet());
        tieBreakers.stream().filter(name -> !name.equals(sortBy) && !masked.contains(name))
                .forEach(name -> terms.add(quote(name) + " ASC"));
        return terms.isEmpty() ? "" : " ORDER BY " + String.join(", ", terms);
    }

    private static ColumnDetail requireVisibleColumn(DatabaseSchemaService.TableMeta meta, String name, String field) {
        ColumnDetail column = meta.columns().stream().filter(candidate -> candidate.columnName().equals(name))
                .findFirst().orElseThrow(() -> invalid(field, "请选择数据表中存在的字段"));
        if (column.masked()) throw invalid(field, "凭据字段不支持筛选或排序");
        return column;
    }

    private static <E extends Enum<E>> E parseOption(Class<E> type, String value, String field, E fallback) {
        if (value == null) return fallback;
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException failure) {
            throw invalid(field, "请选择支持的选项");
        }
    }

    private static String project(ColumnDetail column) {
        if (column.masked()) return "NULL";
        String identifier = quote(column.columnName());
        if (LARGE_TEXT.contains(column.dataType())) {
            String text = category(column) == DataCategory.JSON
                    ? "CAST(" + identifier + " AS CHAR CHARACTER SET utf8mb4)" : identifier;
            return "LEFT(" + text + ", " + TEXT_LIMIT + "), CHAR_LENGTH(" + text + ")";
        }
        if (BLOBS.contains(column.dataType())) {
            return "LEFT(" + identifier + ", " + BINARY_PREVIEW + "), OCTET_LENGTH(" + identifier + ")";
        }
        return identifier;
    }

    private static RowItem readRow(ResultSet rs, List<ColumnDetail> columns) throws SQLException {
        Map<String, Object> values = new LinkedHashMap<>();
        Map<String, Integer> truncated = new LinkedHashMap<>();
        int position = 1;
        for (ColumnDetail column : columns) {
            String name = column.columnName();
            if (column.masked()) {
                values.put(name, MASK);
            } else if (LARGE_TEXT.contains(column.dataType())) {
                values.put(name, rs.getString(position));
                int length = rs.getInt(++position);
                if (length > TEXT_LIMIT) truncated.put(name, length);
            } else if (BLOBS.contains(column.dataType())) {
                byte[] bytes = rs.getBytes(position);
                long length = rs.getLong(++position);
                values.put(name, binaryValue(bytes, length));
            } else {
                values.put(name, readValue(rs, position, category(column)));
            }
            position++;
        }
        return new RowItem(Collections.unmodifiableMap(values), Collections.unmodifiableMap(truncated));
    }

    private static Object readValue(ResultSet rs, int index, DataCategory category) throws SQLException {
        return switch (category) {
            case BOOLEAN -> rs.getObject(index, Boolean.class);
            case BINARY -> {
                byte[] bytes = rs.getBytes(index);
                yield bytes == null ? null : binaryValue(bytes, bytes.length);
            }
            case DATETIME -> {
                LocalDateTime time = rs.getObject(index, LocalDateTime.class);
                yield time == null ? null : time.toInstant(ZoneOffset.UTC).toString();
            }
            default -> rs.getString(index);
        };
    }

    private static String binaryValue(byte[] bytes, long size) {
        if (bytes == null) return null;
        if (size == bytes.length) {
            try {
                String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
                if (text.codePoints().allMatch(DatabaseRowQueryService::printable)) return text;
            } catch (CharacterCodingException ignored) {
                // Invalid UTF-8 is represented using the hexadecimal preview.
            }
        }
        return "0x" + HexFormat.of().formatHex(bytes, 0, Math.min(bytes.length, BINARY_PREVIEW)) + "（" + size + " 字节）";
    }

    private static boolean printable(int codePoint) {
        return !Character.isISOControl(codePoint) && switch (Character.getType(codePoint)) {
            case Character.FORMAT, Character.UNASSIGNED, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> false;
            default -> true;
        };
    }

    private static DataCategory category(ColumnDetail column) {
        String type = column.dataType();
        return switch (type) {
            case "tinyint" -> "tinyint(1)".equals(column.columnType()) ? DataCategory.BOOLEAN : DataCategory.INTEGER;
            case "bit" -> "bit(1)".equals(column.columnType()) ? DataCategory.BOOLEAN : DataCategory.BINARY;
            case "smallint", "mediumint", "int", "bigint", "year" -> DataCategory.INTEGER;
            case "decimal", "numeric", "float", "double" -> DataCategory.DECIMAL;
            case "date" -> DataCategory.DATE;
            case "datetime", "timestamp" -> DataCategory.DATETIME;
            case "json" -> DataCategory.JSON;
            case "binary", "varbinary", "tinyblob", "blob", "mediumblob", "longblob" -> DataCategory.BINARY;
            case "char", "varchar", "tinytext", "text", "mediumtext", "longtext", "enum", "set" -> DataCategory.TEXT;
            default -> DataCategory.OTHER;
        };
    }

    private static boolean large(ColumnDetail column) {
        return LARGE_TEXT.contains(column.dataType()) || BLOBS.contains(column.dataType());
    }

    // Only names returned by the current database metadata are passed here.
    private static String quote(String identifier) {
        return "`" + identifier.replace("`", "``") + "`";
    }

    private static ApiException invalid(String field, String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "请检查请求参数",
                Map.of("fieldErrors", Map.of(field, message)), null);
    }

    private record Filter(String sql, List<Object> args) {}
}
