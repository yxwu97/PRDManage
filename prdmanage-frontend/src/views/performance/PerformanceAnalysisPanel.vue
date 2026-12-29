<script setup lang="ts">
import { useSessionStore } from '../../stores/session'
import { computed, onScopeDispose, ref, shallowRef, watch } from 'vue'
import {
  performanceApi, type PerformanceAnalysis, type PerformanceDimension, type PerformancePeopleFilter, type PerformancePerson,
} from '../../api/performance'
import BusinessSelect from '../../components/common/BusinessSelect.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError } from '../../composables/useFormFeedback'
import { useListState } from '../../composables/useListState'
import { notifyPageScrollIntent, usePageReady } from '../../composables/usePageReturn'
import TrendLineChart from '../overview/TrendLineChart.vue'
import PerformancePeoplePicker from './PerformancePeoplePicker.vue'

const legacy = useSessionStore().user?.legacyLastMonth
const props = defineProps<{ month: string; futureMonth: boolean; peopleFilter: PerformancePeopleFilter }>()
const { state } = useListState('performance-analysis', { dimension: 'TOTAL', trend: '[]', compare: '[]' })
const dimension = computed({
  get: () => state.draft.dimension as PerformanceDimension,
  set: value => { state.draft.dimension = value },
})
const trend = persistedPeople('trend')
const compare = persistedPeople('compare')
const dimensions = { TOTAL: '汇总', ISSUE: '需求与BUG维度', TASK: '研发任务维度' }
const data = shallowRef<PerformanceAnalysis>()
const loading = ref(false)
const failure = ref('')
const heading = ref<HTMLElement>()
let sequence = 0
usePageReady(loading)

function persistedPeople(key: 'trend' | 'compare') {
  return computed<PerformancePerson[]>({
    get: () => JSON.parse(state.draft[key]) as PerformancePerson[],
    set: people => { state.draft[key] = JSON.stringify(people) },
  })
}
function eligible(person: PerformancePerson) {
  return (props.peopleFilter.includeInactive || person.status !== 'DISABLED')
    && (props.peopleFilter.includeDeparted || person.employmentStatus !== 'LEFT')
}
function selectPerson(person: PerformancePerson) {
  trend.value = [person]
  compare.value = [person]
  const target = heading.value
  if (!target) return
  notifyPageScrollIntent()
  target.focus({ preventScroll: true })
  const behavior = window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth'
  target.scrollIntoView({ behavior, block: 'start' })
}
defineExpose({ selectPerson })

async function load() {
  const request = ++sequence
  failure.value = ''
  if (props.futureMonth || (!trend.value.length && !compare.value.length)) {
    data.value = undefined
    loading.value = false
    return
  }
  loading.value = true
  try {
    const result = await performanceApi.analysis({
      ...props.peopleFilter,
      month: props.month,
      dimension: dimension.value,
      trendUserIds: trend.value.map(person => person.userId),
      compareUserId: compare.value[0]?.userId,
    })
    if (request === sequence) data.value = result
  } catch (error) {
    if (request === sequence) {
      data.value = undefined
      failure.value = describeError(error)
    }
  } finally {
    if (request === sequence) loading.value = false
  }
}

const monthLabels = (months: string[]) => months.map(month => ({ label: month, axisLabel: month }))
const trends = computed(() => data.value?.trends.map(({ person, points }) => ({
  key: person.userId,
  label: [person.displayName, person.userNo].join(' · '),
  values: points.map(point => point.score),
})) ?? [])
const comparison = computed(() => {
  const series = data.value?.comparison
  if (!series) return []
  return [
    { key: 'current', label: '本期', values: series.current.map(point => point.score), details: series.current.map(point => point.month) },
    { key: 'previous', label: '上年同期', values: series.previous.map(point => point.score), details: series.previous.map(point => point.month) },
  ]
})

watch(() => props.peopleFilter, () => {
  trend.value = trend.value.filter(eligible)
  compare.value = compare.value.filter(eligible)
}, { flush: 'sync', immediate: true })
watch([() => props.month, () => props.peopleFilter, dimension,
  () => trend.value.map(person => person.userId).join(','), () => compare.value[0]?.userId], load, { immediate: true })
onScopeDispose(() => { sequence++ })
</script>

<template>
  <section class="surface analysis-panel">
    <h2 id="performance-analysis-heading" ref="heading" tabindex="-1">绩效分析</h2>
    <label class="filter-field dimension">考核维度
      <BusinessSelect v-model="dimension" :choices="dimensions" />
    </label>
    <p v-if="legacy" class="muted">归档趋势截至 {{ legacy }}，跨制度月份留空。</p>
    <p v-if="futureMonth || data?.futureMonth" class="muted" role="status">考核月尚未开始</p>
    <template v-else>
      <p v-if="data" class="muted">本期统计截至 {{ data.statEndDate }}，上年同期按对应历史月份月末统计。</p>
      <div class="analysis-grid">
        <section class="analysis-chart">
          <h3>近 12 个月绩效走势</h3>
          <PerformancePeoplePicker v-model="trend" multiple label="选择走势人员" :filter="peopleFilter" />
          <LoadFeedback :loading="loading && trend.length > 0" :failure="trend.length ? failure : ''"
            :empty="!trend.length" empty-text="请选择一位或多位人员查看走势" @retry="load">
            <TrendLineChart v-if="data && trends.length" caption="近 12 个月绩效走势"
              :labels="monthLabels(data.trendMonths)" :series="trends" unit="分" />
          </LoadFeedback>
        </section>
        <section class="analysis-chart">
          <h3>近 6 个月同期对比</h3>
          <PerformancePeoplePicker v-model="compare" label="选择同比人员" :filter="peopleFilter" />
          <LoadFeedback :loading="loading && compare.length > 0" :failure="compare.length ? failure : ''"
            :empty="!compare.length" empty-text="请选择一位人员查看同期对比" @retry="load">
            <TrendLineChart v-if="data?.comparison && comparison.length" caption="近 6 个月同期对比"
              :labels="monthLabels(data.comparison.current.map(point => point.month))" :series="comparison" unit="分" />
          </LoadFeedback>
        </section>
      </div>
    </template>
  </section>
</template>

<style scoped>
.analysis-panel { padding: 16px; }
.analysis-panel h2 { margin: 0 0 12px; font-size: 18px; scroll-margin-top: 96px; }
.dimension { width: min(100%, 240px); }
.analysis-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 430px), 1fr)); gap: 16px; margin-top: 12px; }
.analysis-chart { min-width: 0; padding: 12px; border: 1px solid var(--border); border-radius: 6px; }
.analysis-chart h3 { margin: 0 0 8px; font-size: 15px; }
.analysis-chart :deep(.el-select) { width: 100%; }
</style>
