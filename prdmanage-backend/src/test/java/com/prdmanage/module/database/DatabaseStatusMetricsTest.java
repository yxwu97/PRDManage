package com.prdmanage.module.database;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

class DatabaseStatusMetricsTest {
    @Test
    void calculatesRatiosAndRetainsRealZeroCounters() {
        var variables = new DatabaseStatusService.Values(Map.of("max_connections", "30", "innodb_buffer_pool_size", "65536"));
        var status = new DatabaseStatusService.Values(Map.of(
                "threads_connected", "1", "aborted_connects", "0", "aborted_clients", "6",
                "innodb_buffer_pool_pages_total", "18", "innodb_buffer_pool_pages_free", "7",
                "innodb_buffer_pool_read_requests", "120", "innodb_buffer_pool_reads", "3",
                "innodb_row_lock_waits", "0"));
        var connections = DatabaseStatusService.connectionMetrics(variables, status);
        var innodb = DatabaseStatusService.innodbMetrics(variables, status);
        assertThat(connections.usagePercent()).isEqualTo(3.33);
        assertThat(connections.abortedConnects()).isZero();
        assertThat(connections.abortedClients()).isEqualTo(6);
        assertThat(innodb.bufferPoolSizeBytes()).isEqualTo(65_536);
        assertThat(innodb.usagePercent()).isEqualTo(61.11);
        assertThat(innodb.hitRatioPercent()).isEqualTo(97.5);
        assertThat(innodb.rowLockWaits()).isZero();
        assertThat(innodb.rowLockTimeMs()).isNull();
    }

    @Test
    void preservesMissingValuesAndLeavesRatiosUnavailableWithZeroDenominators() {
        var empty = new DatabaseStatusService.Values(Map.of());
        var noConnections = new DatabaseStatusService.Values(Map.of("max_connections", "0"));
        var noSample = new DatabaseStatusService.Values(Map.of(
                "threads_connected", "0", "innodb_buffer_pool_pages_total", "0", "innodb_buffer_pool_pages_free", "0",
                "innodb_buffer_pool_read_requests", "0", "innodb_buffer_pool_reads", "0"));
        var connections = DatabaseStatusService.connectionMetrics(noConnections, noSample);
        var innodb = DatabaseStatusService.innodbMetrics(empty, noSample);
        assertThat(connections.usagePercent()).isNull();
        assertThat(connections.abortedConnects()).isNull();
        assertThat(connections.abortedClients()).isNull();
        assertThat(innodb.usagePercent()).isNull();
        assertThat(innodb.readRequests()).isZero();
        assertThat(innodb.hitRatioPercent()).isNull();
        assertThat(DatabaseStatusService.innodbMetrics(empty, empty).hitRatioPercent()).isNull();
        assertThat(DatabaseStatusService.connectionMetrics(empty, empty).maxConnections()).isNull();
    }
}
