<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { databaseApi, formatBytes, formatNullableMetric, type TableListResult, type TableSchemaDetail } from '../../../api/database'
import { formatTime } from '../../../utils/format'
import { useDatabaseRequest } from './useDatabaseRequest'

const props = defineProps<{ tables: TableListResult; table: string }>()
const emit = defineEmits<{ select: [name: string]; showData: [] }>()
const keyword = ref('')
const area = ref('')
const { data: detail, pending, error, load } = useDatabaseRequest<TableSchemaDetail>()
const keys: Record<string, string> = { PRI: 'PK', UNI: 'UQ', MUL: 'IX' }
const filtered = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  return props.tables.items.filter(table =>
    (!area.value || table.module === area.value) &&
    (!q || table.tableName.toLowerCase().includes(q) || table.description.toLowerCase().includes(q)))
})

function loadSchema() {
  detail.value = null
  if (props.table) void load(signal => databaseApi.getTableSchema(props.table, signal))
}

watch(() => props.table, loadSchema, { immediate: true })
</script>

<template>
  <div class="db-schema">
    <section class="surface db-schema-sidebar" aria-labelledby="db-table-list">
      <div class="db-card-header">
        <h2 id="db-table-list">数据表</h2>
        <span class="muted">{{ filtered.length === tables.tableCount ? '共' : '匹配' }} {{ filtered.length }} 张表</span>
      </div>
      <div class="db-schema-filters">
        <input v-model="keyword" type="search" aria-label="搜索数据表" placeholder="搜索表名或中文说明">
        <select v-model="area" aria-label="业务域">
          <option value="">全部业务域</option>
          <option v-for="name in tables.modules" :key="name" :value="name">{{ name }}</option>
        </select>
      </div>
      <ul v-if="filtered.length" class="db-table-list" aria-label="数据表清单">
        <li v-for="item in filtered" :key="item.tableName">
          <button type="button" :aria-current="item.tableName === table ? 'true' : undefined"
            @click="emit('select', item.tableName)">
            <code>{{ item.tableName }}</code>
            <small>{{ item.description }}</small>
          </button>
        </li>
      </ul>
      <p v-else class="db-message muted">暂无匹配的数据表</p>
    </section>

    <div class="db-schema-content">
      <p v-if="pending" class="surface db-message" role="status">正在加载表结构…</p>
      <div v-else-if="error" class="surface db-message" role="alert">
        <p class="inline-error">{{ error.message }}</p>
        <button type="button" class="button" @click="loadSchema">重试加载表结构</button>
      </div>
      <p v-else-if="!detail" class="surface db-message muted">请选择一个数据表</p>
      <template v-else>
        <section class="surface db-schema-summary" aria-label="表基础信息">
          <div class="db-card-header">
            <div class="db-record-title">
              <h2><code>{{ detail.table.tableName }}</code></h2>
              <p class="muted">{{ detail.table.description }}</p>
            </div>
            <button type="button" class="button primary" @click="emit('showData')">查看表数据</button>
          </div>
          <dl class="db-table-facts">
            <div><dt>业务域</dt><dd>{{ detail.table.module }}</dd></div>
            <div><dt>存储引擎</dt><dd>{{ detail.table.engine ?? '—' }}</dd></div>
            <div><dt>表排序规则</dt><dd><code>{{ detail.table.tableCollation ?? '—' }}</code></dd></div>
            <div><dt>估算行数</dt><dd>{{ formatNullableMetric(detail.table.estimatedRows) }}</dd></div>
            <div><dt>数据空间</dt><dd>{{ formatBytes(detail.table.dataBytes) }}</dd></div>
            <div><dt>索引空间</dt><dd>{{ formatBytes(detail.table.indexBytes) }}</dd></div>
            <div><dt>总占用空间</dt><dd>{{ formatBytes(detail.table.totalBytes) }}</dd></div>
            <div><dt>表内空闲空间</dt><dd>{{ formatBytes(detail.table.dataFreeBytes) }}</dd></div>
            <div><dt>创建时间</dt><dd>{{ formatTime(detail.table.createTime) }}</dd></div>
            <div><dt>主键顺序</dt><dd><code>{{ detail.primaryKeyColumns.join('，') || '—' }}</code></dd></div>
          </dl>
        </section>

        <section class="surface table-surface" aria-labelledby="db-columns">
          <div class="db-card-header"><h2 id="db-columns">字段结构与说明</h2><span class="muted">{{ detail.columns.length }} 个字段</span></div>
          <div class="table-scroll">
            <table class="data-table db-schema-table" aria-labelledby="db-columns">
              <thead><tr>
                <th>序号</th><th>字段名</th><th>类型</th><th>可空</th><th>键 / 外键目标</th>
                <th>默认值</th><th>额外属性</th><th>字符集 / 排序规则</th><th>字段中文含义说明</th>
              </tr></thead>
              <tbody>
                <tr v-for="column in detail.columns" :key="column.columnName">
                  <td>{{ column.ordinalPosition }}</td>
                  <th scope="row">
                    <code>{{ column.columnName }}</code>
                    <small v-if="column.masked" class="db-masked-tag">已脱敏保护</small>
                  </th>
                  <td><code>{{ column.columnType }}</code></td>
                  <td>{{ column.nullable ? '是' : '否' }}</td>
                  <td>
                    {{ keys[column.columnKey] || (column.foreignKeyTarget ? 'FK' : '—') }}
                    <code v-if="column.foreignKeyTarget" class="db-block">{{ column.foreignKeyTarget }}</code>
                  </td>
                  <td><code>{{ column.defaultValue === '' ? "''" : column.defaultValue ?? '—' }}</code></td>
                  <td><code>{{ column.extra || '—' }}</code></td>
                  <td><code>{{ [column.characterSetName, column.collationName].filter(Boolean).join(' / ') || '—' }}</code></td>
                  <td>{{ column.description }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>

        <section class="surface table-surface" aria-labelledby="db-indexes">
          <div class="db-card-header"><h2 id="db-indexes">索引清单</h2></div>
          <div v-if="detail.indexes.length" class="table-scroll">
            <table class="data-table db-schema-table" aria-labelledby="db-indexes">
              <thead><tr><th>索引名</th><th>唯一</th><th>类型</th><th>索引列顺序</th></tr></thead>
              <tbody>
                <tr v-for="index in detail.indexes" :key="index.indexName">
                  <th scope="row"><code>{{ index.indexName }}</code></th>
                  <td>{{ index.nonUnique ? '否' : '是' }}</td>
                  <td><code>{{ index.indexType }}</code></td>
                  <td>
                    <ul class="db-index-columns">
                      <li v-for="column in index.columns" :key="column.seqInIndex">
                        {{ column.seqInIndex }}. <code>{{ column.columnName ?? '表达式' }}</code>
                        <span v-if="column.collation === 'A' || column.collation === 'D'" class="muted">
                          {{ column.collation === 'A' ? '升序' : '降序' }}
                        </span>
                        <small class="muted">基数 {{ formatNullableMetric(column.cardinality) }}</small>
                      </li>
                    </ul>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
          <p v-else class="db-message muted">此表没有索引</p>
        </section>

        <section class="surface table-surface" aria-labelledby="db-constraints">
          <div class="db-card-header"><h2 id="db-constraints">表级约束</h2></div>
          <div v-if="detail.constraints.length" class="table-scroll">
            <table class="data-table db-schema-table" aria-labelledby="db-constraints">
              <thead><tr><th>约束名</th><th>类型</th><th>约束内容</th></tr></thead>
              <tbody>
                <tr v-for="constraint in detail.constraints" :key="constraint.constraintName">
                  <th scope="row"><code>{{ constraint.constraintName }}</code></th>
                  <td>{{ constraint.constraintType }}</td>
                  <td><code>{{ constraint.detail ?? '—' }}</code></td>
                </tr>
              </tbody>
            </table>
          </div>
          <p v-else class="db-message muted">此表没有表级约束</p>
        </section>
      </template>
    </div>
  </div>
</template>
