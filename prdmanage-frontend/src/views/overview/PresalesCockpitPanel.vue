<script setup lang="ts">
import { computed } from 'vue'
import { overviewApi, type ProjectFilter } from '../../api/overview'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import CockpitTrendFilters from './CockpitTrendFilters.vue'
import IssueMonthlyChart from './IssueMonthlyChart.vue'
import { presalesLink } from './navigation'
import TrendLineChart from './TrendLineChart.vue'
import { useCockpitOwnerTrends } from './useCockpitOwnerTrends'

const props = defineProps<{ project?: ProjectFilter; refreshKey: number; from: string }>()
const emit = defineEmits<{ forbidden: []; invalidProject: [] }>()
const { metrics, selection, includeInactive, loading, failure, ownerIds, ownerOptions, ownerLabels,
  load, changeSelection, changeInactive } = useCockpitOwnerTrends(props, overviewApi.presalesMetrics,
  () => emit('forbidden'), () => emit('invalidProject'))

const dailyCaption = '近 30 天未完成售前技术支持任务'
const dailyLabels = computed(() => (metrics.value?.dailySeries[0]?.points ?? [])
  .map(point => ({ label: point.date, axisLabel: point.date.slice(5) })))
const dailySeries = computed(() => (metrics.value?.dailySeries ?? []).map(line => ({
  key: line.key,
  label: ownerLabels.value.get(line.key) ?? line.label,
  values: line.points.map(point => point.incomplete),
})))
</script>

<template>
  <section class="surface overview-panel cockpit-trends" aria-label="售前技术支持 趋势分析" :aria-busy="loading">
    <header class="overview-panel-header">
      <h2>售前技术支持 趋势分析</h2>
      <span v-if="metrics" class="overview-date">{{ metrics.businessDate }}</span>
    </header>
    <template v-if="metrics">
      <div class="trend-summary">
        <dl class="summary-counts">
          <div>
            <dt><RouterLink class="text-button" :to="presalesLink(project, from)">售前技术支持任务数</RouterLink></dt>
            <dd>{{ metrics.total }}</dd>
          </div>
          <div>
            <dt><RouterLink class="text-button" :to="presalesLink(project, from, true)">未完成数量</RouterLink></dt>
            <dd>{{ metrics.incomplete }}</dd>
          </div>
        </dl>
        <div class="overview-table-scroll owner-breakdown" role="region" aria-label="责任人售前技术支持统计" tabindex="0">
          <table v-if="metrics.byOwner.length" class="overview-table">
            <colgroup><col class="owner-name"><col class="owner-incomplete"><col class="owner-completed" span="2"></colgroup>
            <thead><tr><th scope="col" class="table-name">责任人</th><th scope="col">未完成数量</th>
              <th scope="col">当月完成数量</th><th scope="col">当年完成数量</th></tr></thead>
            <tbody>
              <tr v-for="row in metrics.byOwner" :key="row.ownerId ?? 'unassigned'">
                <td class="table-name">
                  <RouterLink class="text-button" :to="presalesLink(project, from, true, row)">{{ row.displayName }}</RouterLink>
                  <small v-if="row.userNo">{{ row.userNo }}</small>
                </td>
                <td>{{ row.incompleteCount }}</td><td>{{ row.monthCompleted }}</td><td>{{ row.yearCompleted }}</td>
              </tr>
            </tbody>
          </table>
          <p v-else class="overview-empty">暂无相关售前技术支持统计</p>
        </div>
      </div>
      <CockpitTrendFilters label="售前趋势负责人" :selection="selection" :include-inactive="includeInactive"
        :owner-ids="ownerIds" :owner-options="ownerOptions" :owner-labels="ownerLabels"
        @selection="changeSelection" @inactive="changeInactive" />
    </template>
    <LoadFeedback v-if="loading || failure" :loading="loading" :failure="failure" @retry="load" />
    <div v-if="metrics" v-show="!failure" class="trend-charts">
      <section class="trend-chart" :aria-label="dailyCaption">
        <h3>{{ dailyCaption }}</h3>
        <p v-if="metrics.missingEndDateCount" class="trend-note">
          另有 {{ metrics.missingEndDateCount }} 条已关闭售前技术支持任务缺少结束日期，未计入回算。
        </p>
        <TrendLineChart :caption="dailyCaption" :labels="dailyLabels" :series="dailySeries" unit="条" show-latest />
      </section>
      <IssueMonthlyChart :points="metrics.monthly" caption="近 12 个月售前技术支持任务"
        mode-label="售前技术支持同比方式" empty-text="暂无售前技术支持同比数据" show-empty />
    </div>
  </section>
</template>

<style scoped src="./overview.css"></style>
<style scoped src="./cockpit-trends.css"></style>
<style scoped>
.owner-breakdown .overview-table { min-width: 450px; }
.owner-name { width: 36%; }
.owner-incomplete { width: 18%; }
.owner-completed { width: 23%; }
.summary-counts dt .text-button { white-space: normal; text-align: start; overflow-wrap: anywhere; }
</style>
