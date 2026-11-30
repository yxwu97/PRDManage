package com.prdmanage.module.database;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class DatabaseTypes {

    private DatabaseTypes() {}

    public enum FilterOp { EQ, CONTAINS, IS_NULL, IS_NOT_NULL }
    public enum SortDir { ASC, DESC }
    public enum DataCategory { TEXT, INTEGER, DECIMAL, BOOLEAN, DATE, DATETIME, JSON, BINARY, OTHER }

    public record TableSummary(String tableName, String description, String module, String engine,
                               String tableCollation, Long estimatedRows, Long dataBytes, Long indexBytes,
                               Long totalBytes, Long dataFreeBytes, Instant createTime) {}

    public record TableListResult(String databaseName, int tableCount, List<String> modules,
                                  List<TableSummary> items) {}

    public record ColumnDetail(int ordinalPosition, String columnName, String columnType, String dataType,
                               boolean nullable, String columnKey, String defaultValue, String extra,
                               String characterSetName, String collationName, String description,
                               String foreignKeyTarget, boolean masked) {}

    public record IndexColumn(int seqInIndex, String columnName, String collation, Long cardinality) {}

    public record IndexDetail(String indexName, boolean nonUnique, String indexType, List<IndexColumn> columns) {}

    public record ConstraintDetail(String constraintName, String constraintType, String detail) {}

    public record TableSchemaDetail(TableSummary table, List<String> primaryKeyColumns, List<ColumnDetail> columns,
                                    List<IndexDetail> indexes, List<ConstraintDetail> constraints) {}

    public record RowQuery(Integer pageNum, Integer pageSize, String filterColumn, String filterOp,
                           String filterValue, String sortBy, String sortDir) {}

    public record RowColumn(String columnName, String columnType, DataCategory dataCategory, String description,
                            boolean primaryKey, boolean masked) {}

    public record RowItem(Map<String, Object> values, Map<String, Integer> truncatedColumns) {}

    public record TableRowPage(String tableName, String description, int pageNum, int pageSize, long total,
                               String sortBy, SortDir sortDir, List<RowColumn> columns, List<RowItem> items) {}

    public record ConnectionMetrics(Long maxConnections, Long threadsConnected, Long threadsRunning,
                                    Long threadsCreated, Long maxUsedConnections, Long abortedConnects,
                                    Long abortedClients, Double usagePercent) {}

    public record ConnectionPoolMetrics(boolean available, String poolName, Long maximumPoolSize, Long minimumIdle,
                                        Long activeConnections, Long idleConnections, Long totalConnections,
                                        Long threadsAwaitingConnection) {}

    public record WorkloadMetrics(Long questions, Long selectCount, Long insertCount, Long updateCount,
                                  Long deleteCount, Long commitCount, Long rollbackCount, Boolean slowQueryLogEnabled,
                                  Double longQueryTimeSeconds, Long slowQueries) {}

    public record InnoDbMetrics(Long bufferPoolSizeBytes, Long pagesTotal, Long pagesData, Long pagesFree,
                               Double usagePercent, Long readRequests, Long reads, Double hitRatioPercent,
                               Long rowLockWaits, Long rowLockTimeMs) {}

    public record StorageSummary(int tableCount, Long totalEstimatedRows, Long totalDataBytes, Long totalIndexBytes,
                                 Long totalBytes, Long totalDataFreeBytes, List<TableSummary> tables) {}

    public record DatabaseStatusSnapshot(Instant capturedAt, String databaseName, String mysqlVersion,
                                         String serverCharacterSet, String serverCollation, Long uptimeSeconds,
                                         ConnectionMetrics connections, ConnectionPoolMetrics connectionPool,
                                         WorkloadMetrics workload, InnoDbMetrics innodb,
                                         StorageSummary storageSummary) {}
}
