<script setup lang="ts">
import { overviewApi, type ProjectFilter, type RdTaskMetric } from '../../api/overview'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import CockpitTrendFilters from './CockpitTrendFilters.vue'
import IssueMonthlyChart from './IssueMonthlyChart.vue'
import IssueOverdueChart from './IssueOverdueChart.vue'
import { cockpitRdTaskMetricLink } from './navigation'
import { useCockpitOwnerTrends } from './useCockpitOwnerTrends'

const props = defineProps<{ project?: ProjectFilter; from: string; refreshKey: number }>()
const emit = defineEmits<{ forbidden: []; invalidProject: [] }>()
const { metrics, selection, includeInactive, loading, failure, ownerIds, ownerOptions, ownerLabels,
  load, changeSelection, changeInactive } = useCockpitOwnerTrends(props, overviewApi.rdTaskMetrics,
  () => emit('forbidden'), () => emit('invalidProject'))

const labels: Record<RdTaskMetric, string> = {
  overdue: '逾期任务数',
  superOverdue: '超级预警',
  monthCompleted: '当月完成数量',
  inProgressCount: '研发中数量',
  uncompletedCount: '未完成数量',
}
</script>

<template>
  <section class="surface overview-panel cockpit-trends" aria-label="研发任务 逾期与趋势" :aria-busy="loading">
    <header class="overview-panel-header">
      <h2>研发任务 逾期与趋势</h2>
      <span v-if="metrics" class="overview-date">{{ metrics.businessDate }}</span>
    </header>
    <p v-if="project?.projectType === 'INTEGRATION_PROJECT'" class="overview-empty">
      当前所选为集成项目，无关联研发任务
    </p>
    <template v-else>
      <div v-if="metrics" class="trend-summary">
        <dl class="summary-counts">
          <div v-for="(label, key) in labels" :key="key">
            <dt>{{ label }}<small v-if="key === 'superOverdue'">逾期超过 {{ metrics.superOverdueDays }} 天</small></dt>
            <dd>
              <RouterLink v-if="metrics[key] > 0" class="count-link" :class="{ late: key === 'superOverdue' }"
                :to="cockpitRdTaskMetricLink(key, metrics.businessDate, project, from)"
                :aria-label="label + ' ' + metrics[key] + ' 条'">{{ metrics[key] }}</RouterLink>
              <template v-else>{{ metrics[key] }}</template>
            </dd>
          </div>
        </dl>
        <div class="overview-table-scroll owner-breakdown" role="region" aria-label="责任人研发任务统计" tabindex="0">
          <table v-if="metrics.byOwner.length" class="overview-table">
            <colgroup><col class="owner-name"><col v-for="key in Object.keys(labels)" :key="key"></colgroup>
            <thead>
              <tr><th scope="col" class="table-name">责任人</th><th v-for="label in labels" :key="label" scope="col">{{ label }}</th></tr>
            </thead>
            <tbody>
              <tr v-for="row in metrics.byOwner" :key="row.ownerId ?? 'unassigned'">
                <td class="table-name">
                  <RouterLink class="text-button" :to="cockpitRdTaskMetricLink('uncompletedCount', metrics.businessDate, project, from, row)">
                    {{ row.displayName }}
                  </RouterLink>
                  <small v-if="row.userNo">{{ row.userNo }}</small>
                </td>
                <td v-for="(label, key) in labels" :key="key">
                  <RouterLink v-if="row[key] > 0" class="count-link" :class="{ late: key === 'superOverdue' }"
                    :to="cockpitRdTaskMetricLink(key, metrics.businessDate, project, from, row)"
                    :aria-label="row.displayName + ' · ' + label + ' ' + row[key] + ' 条'">{{ row[key] }}</RouterLink>
                  <template v-else>{{ row[key] }}</template>
                </td>
              </tr>
            </tbody>
          </table>
          <p v-else class="overview-empty">暂无相关研发任务统计</p>
        </div>
      </div>
      <CockpitTrendFilters v-if="metrics" label="研发任务趋势负责人" :selection="selection" :include-inactive="includeInactive"
        :owner-ids="ownerIds" :owner-options="ownerOptions" :owner-labels="ownerLabels"
        @selection="changeSelection" @inactive="changeInactive" />
      <LoadFeedback v-if="loading || failure" :loading="loading" :failure="failure" @retry="load" />
      <div v-if="metrics" v-show="!failure" class="trend-charts">
        <IssueOverdueChart caption="近 30 天逾期研发任务" :daily-series="metrics.dailySeries" :owner-labels="ownerLabels"
          :missing-end-date-count="metrics.missingEndDateCount" missing-end-date-description="已结束研发任务缺少完成或取消日期" />
        <IssueMonthlyChart :points="metrics.monthly" caption="近 12 个月研发任务数"
          mode-label="研发任务同比方式" empty-text="暂无研发任务同比数据" show-empty />
      </div>
    </template>
  </section>
</template>

<style scoped src="./overview.css"></style>
<style scoped src="./cockpit-trends.css"></style>
<style scoped>
.owner-breakdown .overview-table { min-width: 600px; }
.owner-name { width: 25%; }
.table-name :is(.text-button, small) { white-space: normal; text-align: start; overflow-wrap: anywhere; }
.count-link { color: var(--accent); text-decoration: underline; text-underline-offset: 3px; }
.count-link.late { color: var(--danger); }
.trend-charts { grid-template-columns: repeat(2, minmax(0, 1fr)); }
@media (max-width: 1050px) { .trend-charts { grid-template-columns: minmax(0, 1fr); } }
</style>
