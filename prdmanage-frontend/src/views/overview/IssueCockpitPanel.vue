<script setup lang="ts">
import { overviewApi, type AlertPeopleFilter, type IssueMetric, type ProjectFilter } from '../../api/overview'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import CockpitTrendFilters from './CockpitTrendFilters.vue'
import IssueMonthlyChart from './IssueMonthlyChart.vue'
import IssueOverdueChart from './IssueOverdueChart.vue'
import { cockpitIssueMetricLink } from './navigation'
import { useCockpitOwnerTrends } from './useCockpitOwnerTrends'

const props = defineProps<{ project?: ProjectFilter; from: string; refreshKey: number }>()
const emit = defineEmits<{ alerts: [people?: AlertPeopleFilter]; forbidden: []; invalidProject: [] }>()
const { metrics, selection, includeInactive, loading, failure, ownerIds, ownerOptions, ownerLabels,
  load, changeSelection, changeInactive } = useCockpitOwnerTrends(props, overviewApi.issueMetrics,
  () => emit('forbidden'), () => emit('invalidProject'))

const columns: { key: IssueMetric; label: string; columnClass: string }[] = [
  { key: 'overdue', label: '逾期工单数', columnClass: 'owner-overdue' },
  { key: 'superOverdue', label: '超级预警', columnClass: 'owner-super' },
  { key: 'monthCompleted', label: '当月完成数量', columnClass: 'owner-completed' },
  { key: 'unresolvedCount', label: '未解决数量', columnClass: 'owner-open' },
  { key: 'openCount', label: '未关闭数量', columnClass: 'owner-open' },
]

function peopleFilter(ownerId: string | null): AlertPeopleFilter {
  return ownerId === null ? { unassigned: true } : { ownerId }
}
</script>

<template>
  <section class="surface overview-panel cockpit-trends" aria-label="需求与 Bug 逾期与趋势" :aria-busy="loading">
    <header class="overview-panel-header">
      <h2>需求与 Bug 逾期与趋势</h2>
      <span v-if="metrics" class="overview-date">{{ metrics.businessDate }}</span>
    </header>
    <template v-if="metrics">
      <div class="trend-summary">
        <dl class="summary-counts">
          <div v-for="column in columns" :key="column.key">
            <dt>{{ column.label }}<small v-if="column.key === 'superOverdue'">逾期超过 {{ metrics.superOverdueDays }} 天</small></dt>
            <dd>
              <RouterLink v-if="metrics[column.key] > 0" class="issue-count-link" :class="{ late: column.key === 'superOverdue' }"
                :to="cockpitIssueMetricLink(column.key, metrics.businessDate, project, from)"
                :aria-label="column.label + ' ' + metrics[column.key] + ' 条'">{{ metrics[column.key] }}</RouterLink>
              <template v-else>{{ metrics[column.key] }}</template>
            </dd>
          </div>
        </dl>
        <div class="overview-table-scroll owner-breakdown" role="region" aria-label="责任人工单统计" tabindex="0">
          <table v-if="metrics.byOwner.length" class="overview-table">
            <colgroup><col class="owner-name"><col v-for="column in columns" :key="column.key" :class="column.columnClass"></colgroup>
            <thead><tr><th scope="col" class="table-name">责任人</th>
              <th v-for="column in columns" :key="column.key" scope="col">{{ column.label }}</th></tr></thead>
            <tbody>
              <tr v-for="row in metrics.byOwner" :key="row.ownerId ?? 'unassigned'">
                <td class="table-name"><button type="button" class="text-button" @click="emit('alerts', peopleFilter(row.ownerId))">{{ row.displayName }}</button>
                  <small v-if="row.userNo">{{ row.userNo }}</small></td>
                <td v-for="column in columns" :key="column.key">
                  <RouterLink v-if="row[column.key] > 0" class="issue-count-link" :class="{ late: column.key === 'superOverdue' }"
                    :to="cockpitIssueMetricLink(column.key, metrics.businessDate, project, from, row)"
                    :aria-label="row.displayName + ' · ' + column.label + ' ' + row[column.key] + ' 条'">{{ row[column.key] }}</RouterLink>
                  <template v-else>{{ row[column.key] }}</template>
                </td>
              </tr>
            </tbody>
          </table>
          <p v-else class="overview-empty">暂无相关工单统计</p>
        </div>
      </div>
      <CockpitTrendFilters label="工单趋势负责人" :selection="selection" :include-inactive="includeInactive"
        :owner-ids="ownerIds" :owner-options="ownerOptions" :owner-labels="ownerLabels"
        @selection="changeSelection" @inactive="changeInactive" />
    </template>

    <LoadFeedback v-if="loading || failure" :loading="loading" :failure="failure" @retry="load" />
    <div v-if="metrics" v-show="!failure" class="trend-charts">
      <IssueOverdueChart :daily-series="metrics.dailySeries" :owner-labels="ownerLabels"
        :missing-end-date-count="metrics.missingEndDateCount" />
      <IssueMonthlyChart :points="metrics.monthly" />
    </div>
  </section>
</template>

<style scoped src="./overview.css"></style>
<style scoped src="./cockpit-trends.css"></style>
<style scoped>
.owner-breakdown .overview-table { min-width: 600px; }
.owner-name { width: 27%; }
.owner-overdue { width: 14%; }
.owner-super { width: 12%; }
.owner-completed { width: 17%; }
.owner-open { width: 15%; }
.issue-count-link { color: var(--accent); text-decoration: underline; text-underline-offset: 3px; }
.issue-count-link.late { color: var(--danger); }
</style>
