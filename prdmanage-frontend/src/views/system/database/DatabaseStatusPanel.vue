<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import {
  databaseApi, formatBytes, formatNullableMetric, formatNullablePercent, formatUptime,
  type DatabaseStatusSnapshot, type TableSummary,
} from '../../../api/database'
import { formatTime } from '../../../utils/format'
import { useDatabaseRequest } from './useDatabaseRequest'

defineEmits<{ showSchema: [table: string]; showData: [table: string] }>()
const { data: snapshot, pending, error, load } = useDatabaseRequest<DatabaseStatusSnapshot>()
const orders = [
  { key: 'totalBytes', label: '总空间' },
  { key: 'dataBytes', label: '数据空间' },
  { key: 'indexBytes', label: '索引空间' },
  { key: 'estimatedRows', label: '估算行数' },
] as const
type StorageOrder = typeof orders[number]['key']
type Metric = { label: string; value: string; percent?: number | null }
const order = ref<StorageOrder>('totalBytes')
const unavailable = '—（暂无样本 / 不可用）'
const display = (text: string) => text === '—' ? unavailable : text
const item = (label: string, value: string | number | null): Metric => ({
  label, value: display(formatNullableMetric(value)),
})
const percentItem = (label: string, percent: number | null): Metric => ({
  label, value: display(formatNullablePercent(percent)), percent,
})
const maxProgress = (percent: number) => Math.min(100, Math.max(0, percent))

function instance(status: DatabaseStatusSnapshot): Metric[] {
  const value = status.connections
  return [
    { label: 'MySQL 版本', value: status.mysqlVersion },
    { label: '运行时长', value: display(formatUptime(status.uptimeSeconds)) },
    { label: '服务端字符集', value: status.serverCharacterSet ?? unavailable },
    { label: '服务端排序规则', value: status.serverCollation ?? unavailable },
    { label: '当前连接 / 最大连接', value: [value.threadsConnected, value.maxConnections]
      .map(count => display(formatNullableMetric(count))).join(' / ') },
    percentItem('连接使用率', value.usagePercent),
    item('并发运行线程', value.threadsRunning), item('累计创建线程', value.threadsCreated),
    item('峰值连接', value.maxUsedConnections), item('累计失败连接', value.abortedConnects),
    item('累计中断连接', value.abortedClients),
  ]
}

function pool(value: DatabaseStatusSnapshot['connectionPool']): Metric[] {
  if (!value.available) return []
  return [
    { label: '连接池名称', value: value.poolName ?? unavailable },
    item('最大连接数', value.maximumPoolSize), item('最小空闲数', value.minimumIdle),
    item('活跃连接', value.activeConnections), item('空闲连接', value.idleConnections),
    item('连接总数', value.totalConnections), item('等待连接线程', value.threadsAwaitingConnection),
  ]
}

function workload(value: DatabaseStatusSnapshot['workload']): Metric[] {
  return [
    item('累计查询', value.questions), item('SELECT 次数', value.selectCount), item('INSERT 次数', value.insertCount),
    item('UPDATE 次数', value.updateCount), item('DELETE 次数', value.deleteCount), item('累计提交', value.commitCount),
    item('累计回滚', value.rollbackCount),
    { label: '慢查询日志', value: value.slowQueryLogEnabled === null ? unavailable : value.slowQueryLogEnabled ? '开启' : '关闭' },
    { label: '慢查询阈值', value: value.longQueryTimeSeconds === null
      ? unavailable : formatNullableMetric(value.longQueryTimeSeconds) + ' 秒' },
    item('累计慢查询', value.slowQueries),
  ]
}

function innodb(value: DatabaseStatusSnapshot['innodb']): Metric[] {
  return [
    { label: '缓冲池容量', value: display(formatBytes(value.bufferPoolSizeBytes)) },
    item('缓冲池总页数', value.pagesTotal), item('缓冲池数据页数', value.pagesData),
    item('缓冲池空闲页数', value.pagesFree), percentItem('缓冲池使用率', value.usagePercent),
    item('缓冲池读请求', value.readRequests), item('缓冲池物理读取', value.reads),
    percentItem('缓冲池命中率', value.hitRatioPercent), item('累计行锁等待', value.rowLockWaits),
    { label: '累计行锁等待耗时', value: value.rowLockTimeMs === null
      ? unavailable : formatNullableMetric(value.rowLockTimeMs) + ' 毫秒' },
  ]
}

const groups = computed(() => {
  const current = snapshot.value
  if (!current) return []
  return [
    { title: 'MySQL 实例与连接', items: instance(current) },
    { title: '应用连接池（HikariCP）', items: pool(current.connectionPool) },
    { title: '查询负载与慢查询', items: workload(current.workload) },
    { title: 'InnoDB 状态', items: innodb(current.innodb) },
  ]
})

function compare(a: TableSummary, b: TableSummary) {
  const left = a[order.value]
  const right = b[order.value]
  if (left === right) return a.tableName.localeCompare(b.tableName)
  if (left === null) return 1
  if (right === null) return -1
  return BigInt(left) > BigInt(right) ? -1 : 1
}
const sortedTables = computed(() => [...(snapshot.value?.storageSummary.tables ?? [])].sort(compare))

function refresh() {
  void load(databaseApi.getStatus)
}
onMounted(refresh)
</script>

<template>
  <div class="db-status">
    <header class="surface db-card-header">
      <p class="muted">采集时间 <time v-if="snapshot" :datetime="snapshot.capturedAt">{{ formatTime(snapshot.capturedAt) }}</time><span v-else>—</span></p>
      <button type="button" class="button primary" :disabled="pending" @click="refresh">刷新状态</button>
    </header>
    <p v-if="pending && !snapshot" class="surface db-message muted" role="status">正在采集数据库状态…</p>
    <p v-if="error" class="surface db-message inline-error" role="alert">{{ error.message }}</p>
    <template v-if="snapshot">
      <div class="db-status-grid">
        <section v-for="group in groups" :key="group.title" class="surface db-status-card" :aria-label="group.title">
          <div class="db-card-header"><h2>{{ group.title }}</h2></div>
          <dl v-if="group.items.length" class="db-metrics">
            <div v-for="metric in group.items" :key="metric.label">
              <dt>{{ metric.label }}</dt>
              <dd>
                {{ metric.value }}
                <progress v-if="metric.percent != null" :aria-label="metric.label" :value="maxProgress(metric.percent)" max="100" />
              </dd>
            </div>
          </dl>
          <p v-else class="db-message muted">{{ unavailable }}</p>
        </section>
      </div>

      <section class="surface table-surface" aria-labelledby="db-storage">
        <div class="db-card-header">
          <h2 id="db-storage">库表容量</h2>
          <label class="db-order">
            <span>排序</span>
            <select v-model="order" aria-label="容量排序">
              <option v-for="option in orders" :key="option.key" :value="option.key">{{ option.label }}</option>
            </select>
          </label>
        </div>
        <dl class="db-table-facts">
          <div><dt>表数</dt><dd>{{ snapshot.storageSummary.tableCount }}</dd></div>
          <div><dt>总估算行数</dt><dd>{{ display(formatNullableMetric(snapshot.storageSummary.totalEstimatedRows)) }}</dd></div>
          <div><dt>数据空间</dt><dd>{{ display(formatBytes(snapshot.storageSummary.totalDataBytes)) }}</dd></div>
          <div><dt>索引空间</dt><dd>{{ display(formatBytes(snapshot.storageSummary.totalIndexBytes)) }}</dd></div>
          <div><dt>总空间</dt><dd>{{ display(formatBytes(snapshot.storageSummary.totalBytes)) }}</dd></div>
          <div><dt>表内空闲空间</dt><dd>{{ display(formatBytes(snapshot.storageSummary.totalDataFreeBytes)) }}</dd></div>
        </dl>
        <div class="table-scroll">
          <table class="data-table db-storage-table" aria-label="逐表容量排行">
            <thead><tr>
              <th scope="col">表名</th><th scope="col">业务域</th>
              <th v-for="option in orders" :key="option.key" scope="col" class="db-numeric"
                :aria-sort="order === option.key ? 'descending' : undefined">{{ option.label }}</th>
              <th scope="col" class="db-numeric">表内空闲空间</th><th scope="col">操作</th>
            </tr></thead>
            <tbody>
              <tr v-for="table in sortedTables" :key="table.tableName">
                <th scope="row" class="db-storage-name">
                  <button type="button" class="text-button" @click="$emit('showSchema', table.tableName)"><code>{{ table.tableName }}</code></button>
                  <small class="db-column-description">{{ table.description }}</small>
                </th>
                <td>{{ table.module }}</td>
                <td class="db-numeric">{{ formatBytes(table.totalBytes) }}</td>
                <td class="db-numeric">{{ formatBytes(table.dataBytes) }}</td>
                <td class="db-numeric">{{ formatBytes(table.indexBytes) }}</td>
                <td class="db-numeric">{{ formatNullableMetric(table.estimatedRows) }}</td>
                <td class="db-numeric">{{ formatBytes(table.dataFreeBytes) }}</td>
                <td class="db-storage-actions">
                  <button type="button" class="text-button" @click="$emit('showSchema', table.tableName)">表结构</button>
                  <button type="button" class="text-button" @click="$emit('showData', table.tableName)">查数据</button>
                </td>
              </tr>
              <tr v-if="!sortedTables.length"><td colspan="8" class="muted">暂无数据表容量</td></tr>
            </tbody>
          </table>
        </div>
      </section>
    </template>
  </div>
</template>
