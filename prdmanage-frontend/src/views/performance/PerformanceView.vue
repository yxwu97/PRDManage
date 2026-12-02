<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { performanceApi, performanceMetrics, type PerformanceMetric, type PerformanceRow } from '../../api/performance'
import BusinessResults from '../../components/common/BusinessResults.vue'
import ExportDialog from '../../components/common/ExportDialog.vue'
import ListFilters from '../../components/common/ListFilters.vue'
import { useBusinessList } from '../../composables/useBusinessList'
import { useListState } from '../../composables/useListState'
import { useSessionStore } from '../../stores/session'
import PerformanceIssueDrawer from './PerformanceIssueDrawer.vue'
import ScoreDetailDrawer from './ScoreDetailDrawer.vue'

const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const currentMonth = new Intl.DateTimeFormat('sv-SE', {
  year: 'numeric', month: '2-digit', timeZone: 'Asia/Shanghai',
}).format()
const isMonth = (value: unknown): value is string =>
  typeof value === 'string' && /^[1-9]\d{3}-(?:0[1-9]|1[0-2])$/.test(value)
const defaults = { month: currentMonth, q: '', includeInactive: '' }
const applied = {
  month: isMonth(route.query.month) ? route.query.month : currentMonth,
  q: typeof route.query.q === 'string' ? route.query.q.trim().slice(0, 120) : '',
  includeInactive: route.query.includeInactive === 'true' ? 'true' : '',
}
const { state, query, changeSize } = useListState('performance', defaults)
if (state.filters.month !== applied.month || state.filters.q !== applied.q
  || state.filters.includeInactive !== applied.includeInactive) {
  state.draft = { ...applied }
  query()
}
const filters = computed(() => ({
  month: state.filters.month,
  q: state.filters.q || undefined,
  includeInactive: state.filters.includeInactive === 'true',
}))
const { rows, total, loading, failure, load } = useBusinessList(state, filters, performanceApi.list)
const canExport = computed(() => session.can('PERFORMANCE', 'EXPORT'))
const exportOpen = ref(false)
const scoreOpen = ref(false)
const issueOpen = ref(false)
const selectedPerson = ref<PerformanceRow>()
const selectedMetric = ref<PerformanceMetric>()

function location(values: typeof defaults) {
  return { path: route.path, query: {
    month: isMonth(values.month) ? values.month : currentMonth,
    q: values.q.trim() || undefined,
    includeInactive: values.includeInactive || undefined,
  } }
}

function apply(values = state.draft) {
  const next = location(values)
  if (router.resolve(next).fullPath !== route.fullPath) {
    void router.replace(next)
    return
  }
  state.draft = { month: next.query.month, q: next.query.q ?? '', includeInactive: next.query.includeInactive ?? '' }
  query()
}

function showIssues(person: PerformanceRow, metric: PerformanceMetric) {
  selectedPerson.value = person
  selectedMetric.value = metric
  issueOpen.value = true
}

function showScore(person: PerformanceRow) {
  selectedPerson.value = person
  scoreOpen.value = true
}

onMounted(() => {
  if (route.query.month !== applied.month) void router.replace(location(applied))
})
</script>

<template>
  <div class="actions page-actions performance-toolbar">
    <p class="muted">按当前工单归属、状态及有效关闭日期实时回算</p>
    <button v-if="canExport" class="button" type="button" @click="exportOpen = true">导出</button>
  </div>
  <ListFilters @query="apply()" @reset="apply(defaults)">
    <label class="filter-field">考核月份
      <input v-model="state.draft.month" type="month" min="1000-01" max="9999-12" required @change="apply()" />
    </label>
    <label class="filter-field">姓名或账号
      <input v-model="state.draft.q" maxlength="120" placeholder="输入姓名或账号" />
    </label>
    <div class="filter-field performance-inactive">
      <label class="form-check"><input v-model="state.draft.includeInactive" type="checkbox" true-value="true"
        false-value="" />包含已停用人员</label>
    </div>
  </ListFilters>
  <BusinessResults title="月度考核" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="loading" :failure="failure" @retry="load" @page="state.pageNum = $event" @size="changeSize">
    <table class="list-table performance-table">
      <thead>
        <tr>
          <th scope="col" class="table-name">人员</th>
          <th v-for="metric in performanceMetrics" :key="metric.key" scope="col" class="performance-number">{{ metric.label }}</th>
          <th scope="col" class="performance-number">考核得分</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="row in rows" :key="row.userId">
          <td class="table-name">
            {{ row.displayName }}<small class="muted">{{ row.userNo }}<template v-if="row.status === 'DISABLED'"> · 已停用</template></small>
          </td>
          <td v-for="(metric, code) in performanceMetrics" :key="code" class="performance-number">
            <button v-if="row[metric.key] > 0" class="text-button performance-link" type="button"
              :aria-label="`${row.displayName} ${metric.label} ${row[metric.key]} 条`"
              @click="showIssues(row, code)">{{ row[metric.key] }}</button>
            <template v-else>0</template>
          </td>
          <td class="performance-number">
            <button class="text-button performance-link" type="button"
              :aria-label="`${row.displayName} 考核得分 ${row.score.toFixed(1)}`"
              @click="showScore(row)">{{ row.score.toFixed(1) }}</button>
          </td>
        </tr>
      </tbody>
    </table>
  </BusinessResults>
  <ExportDialog v-if="canExport" v-model="exportOpen" resource="performance" :filters="filters"
    :page-num="state.pageNum" :page-size="state.pageSize" />
  <PerformanceIssueDrawer v-if="issueOpen && selectedPerson && selectedMetric" v-model="issueOpen" class="performance-drawer"
    :person="selectedPerson" :metric="selectedMetric" :month="filters.month" :from="route.fullPath" />
  <ScoreDetailDrawer v-if="scoreOpen && selectedPerson" v-model="scoreOpen" class="performance-drawer"
    :person="selectedPerson" :month="filters.month" :from="route.fullPath" />
</template>

<style scoped>
.performance-drawer { width: 960px; max-width: calc(100% - 32px); }
.performance-toolbar { justify-content: space-between; }
.performance-toolbar p { margin: 0; }
.performance-inactive { align-self: end; }
.performance-inactive .form-check { min-height: 36px; }
.performance-table { min-width: 740px; }
.performance-table .table-name { width: 190px; max-width: 210px; }
.performance-table small { display: block; margin-top: 3px; }
.performance-number { text-align: right; white-space: nowrap; font-variant-numeric: tabular-nums; }
.performance-link { min-height: 28px; }
</style>
