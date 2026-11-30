<script setup lang="ts">
import { computed, onScopeDispose, ref, watch } from 'vue'
import { useRoute, useRouter, type LocationQueryRaw } from 'vue-router'
import { analyticsApi, type PresalesTrendAnalytics, type TrendGranularity } from '../../api/analytics'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError } from '../../composables/useFormFeedback'
import TrendLineChart from '../overview/TrendLineChart.vue'

const props = defineProps<{ refreshKey: number }>()
const emit = defineEmits<{ loaded: [date: string] }>()
const route = useRoute()
const router = useRouter()
const data = ref<PresalesTrendAnalytics>()
const loading = ref(false)
const failure = ref('')
let sequence = 0

const granularities: Record<TrendGranularity, string> = { MONTH: '按月', YEAR: '按年' }
const volumeGranularity = computed(() => granularity(route.query.volumeGranularity))
const statusGranularity = computed(() => granularity(route.query.statusGranularity))
const volumeYear = computed(() => year(route.query.volumeYear))
const statusYear = computed(() => year(route.query.statusYear))
const volumeChart = computed(() => {
  const volume = data.value?.volume
  if (!volume) return
  return {
    labels: volume.points.map(periodLabel),
    series: [
      { key: 'current', label: volume.currentLabel, values: volume.points.map(point => point.currentCount) },
      { key: 'previous', label: volume.previousLabel, values: volume.points.map(point => point.previousCount),
        details: volume.points.map(point => point.previousPeriod) },
    ],
  }
})
const statusCharts = computed(() => (data.value?.byStatus ?? []).map(status => ({
  key: status.status,
  label: status.label,
  labels: status.points.map(periodLabel),
  series: [{ key: status.status, label: status.label, values: status.points.map(point => point.count) }],
})))

function granularity(value: unknown): TrendGranularity {
  return value === 'YEAR' ? 'YEAR' : 'MONTH'
}

function year(value: unknown) {
  return typeof value === 'string' && /^[1-9][0-9]{3}$/.test(value) ? Number(value) : undefined
}

function periodLabel(point: { period: string; axisLabel: string }) {
  return { label: point.period, axisLabel: point.axisLabel }
}

function updateQuery(query: LocationQueryRaw) {
  void router.replace({ query: { ...route.query, ...query } })
}

function selectYear(key: 'volumeYear' | 'statusYear', event: Event) {
  updateQuery({ [key]: (event.target as HTMLSelectElement).value })
}

async function load() {
  const request = ++sequence
  loading.value = true
  failure.value = ''
  try {
    const result = await analyticsApi.presalesTrends({
      volumeGranularity: volumeGranularity.value, volumeYear: volumeYear.value,
      statusGranularity: statusGranularity.value, statusYear: statusYear.value,
    })
    if (request !== sequence) return
    data.value = result
    emit('loaded', result.businessDate)
  } catch (error) {
    if (request === sequence) failure.value = describeError(error)
  } finally {
    if (request === sequence) loading.value = false
  }
}

watch([volumeGranularity, volumeYear, statusGranularity, statusYear, () => props.refreshKey], load, { immediate: true })
onScopeDispose(() => { sequence++ })
</script>

<template>
  <div class="presales-trends" aria-label="售前技术支持趋势统计" :aria-busy="loading">
    <LoadFeedback v-if="!data || failure" :loading="loading" :failure="failure" @retry="load" />
    <template v-if="data && !failure">
      <section class="surface presales-trend-panel" aria-label="售前技术支持数量统计">
        <header class="presales-trend-heading">
          <h2>售前技术支持数量统计（按申请日期）</h2>
          <div class="actions trend-filters" role="group" aria-label="数量同比筛选">
            <button v-for="(label, mode) in granularities" :key="mode" class="button" type="button"
              :aria-pressed="mode === volumeGranularity" @click="updateQuery({ volumeGranularity: mode })">{{ label }}</button>
            <select aria-label="数量统计年份" :value="volumeYear ?? data.volume.year" @change="selectYear('volumeYear', $event)">
              <option v-for="option in data.availableYears" :key="option" :value="option">{{ option }} 年</option>
            </select>
          </div>
        </header>
        <TrendLineChart v-if="volumeChart" caption="售前技术支持数量同比" :labels="volumeChart.labels"
          :series="volumeChart.series" unit="条" />
      </section>
      <section class="surface presales-trend-panel" aria-label="按状态的售前技术支持数量统计">
        <header class="presales-trend-heading">
          <h2>按状态的售前技术支持数量统计（按申请日期）</h2>
          <div class="actions trend-filters" role="group" aria-label="状态趋势筛选">
            <button v-for="(label, mode) in granularities" :key="mode" class="button" type="button"
              :aria-pressed="mode === statusGranularity" @click="updateQuery({ statusGranularity: mode })">{{ label }}</button>
            <select aria-label="状态统计年份" :value="statusYear ?? data.statusYear" @change="selectYear('statusYear', $event)">
              <option v-for="option in data.availableYears" :key="option" :value="option">{{ option }} 年</option>
            </select>
          </div>
        </header>
        <div class="presales-status-grid">
          <article v-for="chart in statusCharts" :key="chart.key" class="presales-status-card">
            <h3>{{ chart.label }}</h3>
            <TrendLineChart :caption="`售前技术支持 ${chart.label}`" :labels="chart.labels" :series="chart.series" unit="条" />
          </article>
        </div>
      </section>
    </template>
  </div>
</template>

<style scoped>
.presales-trends { display: grid; gap: 16px; margin-top: 16px; max-width: 1444px; }
.presales-trend-panel { padding: 14px 16px 10px; min-width: 0; }
.presales-trend-heading { display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center; gap: 8px 16px; }
.presales-trend-heading h2, .presales-status-card h3 { margin: 0; font-size: 15px; }
.trend-filters { gap: 5px; }
.trend-filters .button, .trend-filters select { min-height: 30px; padding: 4px 9px; font-size: 12px; }
.trend-filters .button[aria-pressed=true] { border-color: var(--accent); color: var(--accent); background: var(--hover); }
.presales-status-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; margin-top: 12px; }
.presales-status-card { min-width: 0; padding: 12px; border: 1px solid var(--border); border-radius: 6px; }
@media (max-width: 870px) {
  .presales-status-grid { grid-template-columns: minmax(0, 1fr); }
}
</style>
