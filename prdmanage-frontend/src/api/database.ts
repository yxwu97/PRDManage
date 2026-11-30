import { request } from '../utils/http'

export type FilterOp = 'EQ' | 'CONTAINS' | 'IS_NULL' | 'IS_NOT_NULL'
export type SortDir = 'ASC' | 'DESC'
export type DataCategory = 'TEXT' | 'INTEGER' | 'DECIMAL' | 'BOOLEAN' | 'DATE' | 'DATETIME' | 'JSON' | 'BINARY' | 'OTHER'
export type RowValue = string | boolean | null
type Counter = string | null

export interface TableSummary {
  tableName: string
  description: string
  module: string
  engine: string | null
  tableCollation: string | null
  estimatedRows: Counter
  dataBytes: Counter
  indexBytes: Counter
  totalBytes: Counter
  dataFreeBytes: Counter
  createTime: string | null
}

export interface TableListResult {
  databaseName: string
  tableCount: number
  modules: string[]
  items: TableSummary[]
}

export interface ColumnDetail {
  ordinalPosition: number
  columnName: string
  columnType: string
  dataType: string
  nullable: boolean
  columnKey: string
  defaultValue: string | null
  extra: string
  characterSetName: string | null
  collationName: string | null
  description: string
  foreignKeyTarget: string | null
  masked: boolean
}

interface IndexColumn {
  seqInIndex: number
  columnName: string | null
  collation: string | null
  cardinality: Counter
}

interface IndexDetail {
  indexName: string
  nonUnique: boolean
  indexType: string
  columns: IndexColumn[]
}

interface ConstraintDetail {
  constraintName: string
  constraintType: string
  detail: string | null
}

export interface TableSchemaDetail {
  table: TableSummary
  primaryKeyColumns: string[]
  columns: ColumnDetail[]
  indexes: IndexDetail[]
  constraints: ConstraintDetail[]
}

export interface RowColumn {
  columnName: string
  columnType: string
  dataCategory: DataCategory
  description: string
  primaryKey: boolean
  masked: boolean
}

export interface RowItem {
  values: Record<string, RowValue>
  truncatedColumns: Record<string, number>
}

export interface RowQuery {
  pageNum: number
  pageSize: number
  filterColumn?: string
  filterOp?: FilterOp
  filterValue?: string
  sortBy?: string
  sortDir?: SortDir
}

export interface TableRowPage {
  tableName: string
  description: string
  pageNum: number
  pageSize: number
  total: string
  sortBy: string | null
  sortDir: SortDir | null
  columns: RowColumn[]
  items: RowItem[]
}

interface ConnectionMetrics {
  maxConnections: Counter
  threadsConnected: Counter
  threadsRunning: Counter
  threadsCreated: Counter
  maxUsedConnections: Counter
  abortedConnects: Counter
  abortedClients: Counter
  usagePercent: number | null
}

interface ConnectionPoolMetrics {
  available: boolean
  poolName: string | null
  maximumPoolSize: Counter
  minimumIdle: Counter
  activeConnections: Counter
  idleConnections: Counter
  totalConnections: Counter
  threadsAwaitingConnection: Counter
}

interface WorkloadMetrics {
  questions: Counter
  selectCount: Counter
  insertCount: Counter
  updateCount: Counter
  deleteCount: Counter
  commitCount: Counter
  rollbackCount: Counter
  slowQueryLogEnabled: boolean | null
  longQueryTimeSeconds: number | null
  slowQueries: Counter
}

interface InnoDbMetrics {
  bufferPoolSizeBytes: Counter
  pagesTotal: Counter
  pagesData: Counter
  pagesFree: Counter
  usagePercent: number | null
  readRequests: Counter
  reads: Counter
  hitRatioPercent: number | null
  rowLockWaits: Counter
  rowLockTimeMs: Counter
}

interface StorageSummary {
  tableCount: number
  totalEstimatedRows: Counter
  totalDataBytes: Counter
  totalIndexBytes: Counter
  totalBytes: Counter
  totalDataFreeBytes: Counter
  tables: TableSummary[]
}

export interface DatabaseStatusSnapshot {
  capturedAt: string
  databaseName: string
  mysqlVersion: string
  serverCharacterSet: string | null
  serverCollation: string | null
  uptimeSeconds: Counter
  connections: ConnectionMetrics
  connectionPool: ConnectionPoolMetrics
  workload: WorkloadMetrics
  innodb: InnoDbMetrics
  storageSummary: StorageSummary
}

const base = '/system/database'
const tables = base + '/tables'

export const databaseApi = {
  listTables: (params?: { q?: string; module?: string }, signal?: AbortSignal) =>
    request<TableListResult>({ url: tables, params, signal }),
  getTableSchema: (tableName: string, signal?: AbortSignal) =>
    request<TableSchemaDetail>({ url: `${tables}/${encodeURIComponent(tableName)}/schema`, signal }),
  listTableRows: (tableName: string, params: RowQuery, signal?: AbortSignal) =>
    request<TableRowPage>({ url: `${tables}/${encodeURIComponent(tableName)}/rows`, params, signal }),
  getStatus: (signal?: AbortSignal) =>
    request<DatabaseStatusSnapshot>({ url: base + '/status', signal }),
}

const numberFormat = new Intl.NumberFormat('zh-CN', { maximumFractionDigits: 2 })
const byteUnits = ['B', 'KiB', 'MiB', 'GiB', 'TiB', 'PiB', 'EiB'] as const

export function formatNullableMetric(value: string | number | null) {
  return value === null ? '—' : numberFormat.format(typeof value === 'string' ? BigInt(value) : value)
}

export function formatNullablePercent(value: number | null) {
  return value === null ? '—' : `${numberFormat.format(value)}%`
}

export function formatBytes(value: Counter) {
  if (value === null) return '—'
  const bytes = BigInt(value)
  let divisor = 1n
  let unit = 0
  while (bytes >= divisor * 1024n && unit < byteUnits.length - 1) {
    divisor *= 1024n
    unit++
  }
  if (!unit) return `${numberFormat.format(bytes)} B`
  const rounded = (bytes * 100n + divisor / 2n) / divisor
  const integer = numberFormat.format(rounded / 100n)
  const fraction = String(rounded % 100n).padStart(2, '0').replace(/0+$/, '')
  return `${integer}${fraction ? '.' + fraction : ''} ${byteUnits[unit]}`
}

export function formatUptime(value: Counter) {
  if (value === null) return '—'
  const seconds = BigInt(value)
  const days = seconds / 86400n
  const hours = seconds / 3600n % 24n
  const minutes = seconds / 60n % 60n
  return `${days ? days + ' 天 ' : ''}${hours} 小时 ${minutes} 分 ${seconds % 60n} 秒`
}
