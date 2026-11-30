<script setup lang="ts">
import { computed, reactive, ref, shallowRef, watch } from 'vue'
import DetailsDrawer from '../../../components/common/DetailsDrawer.vue'
import ListPager from '../../../components/common/ListPager.vue'
import {
  databaseApi, type FilterOp, type RowColumn, type RowItem, type RowQuery,
  type RowValue, type TableRowPage, type TableSummary,
} from '../../../api/database'
import { ApiError } from '../../../utils/http'
import { useDatabaseRequest } from './useDatabaseRequest'

const props = defineProps<{ tables: TableSummary[]; table: string }>()
const emit = defineEmits<{ select: [name: string]; showSchema: [] }>()
const operators = [
  { key: 'EQ', label: '等于' },
  { key: 'CONTAINS', label: '包含' },
  { key: 'IS_NULL', label: '为空' },
  { key: 'IS_NOT_NULL', label: '非空' },
] as const
const draft = reactive({ column: '', op: 'EQ' as FilterOp, value: '' })
const defaults: RowQuery = { pageNum: 1, pageSize: 10 }
const query = ref<RowQuery>({ ...defaults })
const { data: page, pending, error, load } = useDatabaseRequest<TableRowPage>()
const selectedRow = shallowRef<RowItem | null>(null)
const drawerOpen = computed({
  get: () => selectedRow.value !== null,
  set: open => { if (!open) selectedRow.value = null },
})
const availableColumns = computed(() => page.value?.columns.filter(column => !column.masked) ?? [])
const filterOps = computed(() => {
  const column = availableColumns.value.find(item => item.columnName === draft.column)
  const stringStorageKey = props.table === 't_file' && column?.columnName === 'storage_key'
  return column?.dataCategory === 'BINARY' && !stringStorageKey ? operators.slice(2) : operators
})
const needsValue = computed(() => draft.op === 'EQ' || draft.op === 'CONTAINS')
const fieldErrors = computed(() => error.value instanceof ApiError ? error.value.details.fieldErrors : undefined)

async function readRows(params: RowQuery) {
  if (!props.table) return
  selectedRow.value = null
  const tableName = props.table
  const result = await load(signal => databaseApi.listTableRows(tableName, params, signal))
  if (result) query.value = params
}

function clearDraft() {
  Object.assign(draft, { column: '', op: 'EQ', value: '' })
}

function changeColumn() {
  draft.op = filterOps.value[0].key
  draft.value = ''
}

function applyFilter() {
  void readRows({
    ...query.value,
    pageNum: 1,
    filterColumn: draft.column || undefined,
    filterOp: draft.column ? draft.op : undefined,
    filterValue: draft.column && needsValue.value ? draft.value : undefined,
  })
}

function reset() {
  clearDraft()
  void readRows({ ...defaults, pageSize: query.value.pageSize })
}

function sort(column: RowColumn) {
  const sortBy = column.columnName
  const descending = query.value.sortBy === sortBy && query.value.sortDir === 'ASC'
  void readRows({ ...query.value, pageNum: 1, sortBy, sortDir: descending ? 'DESC' : 'ASC' })
}

function textOf(value: RowValue | undefined) {
  return value == null ? '—' : String(value)
}

function summary(value: RowValue | undefined) {
  const text = textOf(value)
  const limit = text.match(/^[\s\S]{160}/u)?.[0]
  return limit && limit.length < text.length ? limit + '…' : text
}

function formattedJson(value: string) {
  try {
    JSON.parse(value)
  } catch {
    return value
  }
  // Indent the original tokens so long JSON numbers retain their exact digits.
  const tokens = value.match(/"(?:\\[\s\S]|[^"\\])*"|[{}\[\],:]|[^\s{}\[\],:"]+/g) ?? []
  let depth = 0
  let formatted = ''
  tokens.forEach((token, index) => {
    if (token === '}' || token === ']') {
      depth--
      if (tokens[index - 1] !== '{' && tokens[index - 1] !== '[') formatted += '\n' + '  '.repeat(depth)
    }
    formatted += token
    if (token === '{' || token === '[') {
      depth++
      if (tokens[index + 1] !== '}' && tokens[index + 1] !== ']') formatted += '\n' + '  '.repeat(depth)
    }
    if (token === ',') formatted += '\n' + '  '.repeat(depth)
    if (token === ':') formatted += ' '
  })
  return formatted
}

function detailValue(row: RowItem, column: RowColumn) {
  const value = row.values[column.columnName]
  return column.dataCategory === 'JSON' && typeof value === 'string' && !row.truncatedColumns[column.columnName]
    ? formattedJson(value)
    : textOf(value)
}

watch(() => props.table, () => {
  page.value = null
  clearDraft()
  query.value = { ...defaults }
  void readRows(query.value)
}, { immediate: true })
</script>

<template>
  <div class="db-data">
    <section class="surface db-data-controls" aria-label="数据查看条件">
      <div class="db-control-bar">
        <label class="db-control db-target-table">
          <span>数据表</span>
          <select :value="table" aria-label="数据表" @change="emit('select', ($event.target as HTMLSelectElement).value)">
            <option v-if="!tables.some(item => item.tableName === table)" :value="table">{{ table || '请选择数据表' }}</option>
            <option v-for="item in tables" :key="item.tableName" :value="item.tableName">{{ item.tableName }}（{{ item.description }}）</option>
          </select>
        </label>
        <button type="button" class="button" :disabled="!table" @click="emit('showSchema')">查看表结构</button>
      </div>
      <form class="db-control-bar db-filters" @submit.prevent="applyFilter">
        <label class="db-control">
          <span>筛选字段</span>
          <select v-model="draft.column" aria-label="筛选字段" :disabled="!availableColumns.length || pending" @change="changeColumn">
            <option value="">请选择字段</option>
            <option v-for="column in availableColumns" :key="column.columnName" :value="column.columnName">
              {{ column.columnName }}（{{ column.description }}）
            </option>
          </select>
          <small v-if="fieldErrors?.filterColumn" class="inline-error">{{ fieldErrors.filterColumn }}</small>
        </label>
        <label class="db-control">
          <span>条件</span>
          <select v-model="draft.op" aria-label="条件" :disabled="!draft.column || pending">
            <option v-for="operator in filterOps" :key="operator.key" :value="operator.key">{{ operator.label }}</option>
          </select>
          <small v-if="fieldErrors?.filterOp" class="inline-error">{{ fieldErrors.filterOp }}</small>
        </label>
        <label class="db-control db-filter-value">
          <span>筛选值</span>
          <input v-model="draft.value" aria-label="筛选值" type="text" :disabled="!draft.column || !needsValue || pending"
            :aria-invalid="!!fieldErrors?.filterValue" :aria-describedby="fieldErrors?.filterValue ? 'db-filter-error' : undefined">
          <small v-if="fieldErrors?.filterValue" id="db-filter-error" class="inline-error">{{ fieldErrors.filterValue }}</small>
        </label>
        <button type="submit" class="button primary" :disabled="!table || pending">查询</button>
        <button type="button" class="button" :disabled="!table || pending" @click="reset">重置</button>
      </form>
    </section>

    <section class="surface table-surface" aria-label="表数据">
      <div class="db-card-header">
        <div class="db-record-title"><h2>表数据</h2><p v-if="page" class="muted">{{ page.description }}</p></div>
      </div>
      <p v-if="pending" class="db-message muted" role="status">正在读取表数据…</p>
      <div v-if="error" class="db-message" role="alert">
        <p class="inline-error">{{ error.message }}</p>
        <button v-if="!page" type="button" class="button" @click="readRows(query)">重试加载表数据</button>
      </div>
      <p v-if="!table" class="db-message muted">请选择一个数据表</p>
      <template v-if="page">
        <div class="table-scroll">
          <table class="data-table db-row-table" aria-label="数据查看记录">
            <thead><tr>
              <th v-for="column in page.columns" :key="column.columnName" scope="col"
                :aria-sort="query.sortBy === column.columnName ? (query.sortDir === 'ASC' ? 'ascending' : 'descending') : undefined">
                <button v-if="!column.masked" type="button" class="text-button db-sort-button"
                  :aria-label="'按 ' + column.columnName + ' 排序'" :disabled="pending" @click="sort(column)">
                  <code>{{ column.columnName }}</code>
                  <span class="db-sort-icon" aria-hidden="true">{{ query.sortBy === column.columnName ? (query.sortDir === 'ASC' ? '↑' : '↓') : '↕' }}</span>
                </button>
                <code v-else>{{ column.columnName }}</code>
                <small class="db-column-description">{{ column.description }}</small>
              </th>
              <th scope="col" class="db-row-action">操作</th>
            </tr></thead>
            <tbody>
              <tr v-for="(row, index) in page.items" :key="index" @click="selectedRow = row">
                <td v-for="column in page.columns" :key="column.columnName">
                  <span class="db-cell">{{ summary(row.values[column.columnName]) }}</span>
                </td>
                <td class="db-row-action">
                  <button type="button" class="text-button" @click.stop="selectedRow = row">查看详情</button>
                </td>
              </tr>
              <tr v-if="!page.items.length"><td :colspan="page.columns.length + 1" class="muted">暂无符合条件的数据</td></tr>
            </tbody>
          </table>
        </div>
        <ListPager :total="page.total" :page-num="page.pageNum" :page-size="page.pageSize" :disabled="pending"
          @page="readRows({ ...query, pageNum: $event })" @size="readRows({ ...query, pageNum: 1, pageSize: $event })" />
      </template>
    </section>

    <DetailsDrawer v-model="drawerOpen" title="行详情">
      <template v-if="selectedRow && page">
        <p class="muted db-drawer-table"><code>{{ page.tableName }}</code> · {{ page.description }}</p>
        <dl class="db-row-details">
          <div v-for="column in page.columns" :key="column.columnName">
            <dt><code>{{ column.columnName }}</code><small>{{ column.description }}</small></dt>
            <dd><pre>{{ detailValue(selectedRow, column) }}</pre>
              <p v-if="selectedRow.truncatedColumns[column.columnName]" class="muted db-truncation">
                已截断，原始长度 {{ selectedRow.truncatedColumns[column.columnName] }} 字符
              </p>
            </dd>
          </div>
        </dl>
      </template>
    </DetailsDrawer>
  </div>
</template>
