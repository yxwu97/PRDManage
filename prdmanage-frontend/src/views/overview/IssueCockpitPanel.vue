<script setup lang="ts">
import { overviewApi, type AlertPeopleFilter, type ProjectFilter } from '../../api/overview'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import CockpitTrendFilters from './CockpitTrendFilters.vue'
import IssueMonthlyChart from './IssueMonthlyChart.vue'
import IssueOverdueChart from './IssueOverdueChart.vue'
import { useCockpitOwnerTrends } from './useCockpitOwnerTrends'

const props = defineProps<{ project?: ProjectFilter; refreshKey: number }>()
const emit = defineEmits<{ alerts: [people?: AlertPeopleFilter]; forbidden: []; invalidProject: [] }>()
const { metrics, selection, includeInactive, loading, failure, ownerIds, ownerOptions, ownerLabels,
  load, changeSelection, changeInactive } = useCockpitOwnerTrends(props, overviewApi.issueMetrics,
  () => emit('forbidden'), () => emit('invalidProject'))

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
          <div>
            <dt><button type="button" class="text-button" @click="emit('alerts')">逾期工单数</button></dt>
            <dd>{{ metrics.overdue }}</dd>
          </div>
          <div>
            <dt>超级预警<small>逾期超过 {{ metrics.superOverdueDays }} 天</small></dt>
            <dd class="late">{{ metrics.superOverdue }}</dd>
          </div>
        </dl>
        <div class="overview-table-scroll owner-breakdown" role="region" aria-label="责任人工单统计" tabindex="0">
          <table v-if="metrics.byOwner.length" class="overview-table">
            <colgroup><col class="owner-name"><col class="owner-overdue"><col class="owner-super">
              <col class="owner-completed"><col class="owner-open"><col class="owner-open"></colgroup>
            <thead><tr><th scope="col" class="table-name">责任人</th><th scope="col">逾期工单数</th>
              <th scope="col">超级预警</th><th scope="col">当月完成数量</th><th scope="col">未解决数量</th><th scope="col">未关闭数量</th></tr></thead>
            <tbody>
              <tr v-for="row in metrics.byOwner" :key="row.ownerId ?? 'unassigned'">
                <td class="table-name"><button type="button" class="text-button" @click="emit('alerts', peopleFilter(row.ownerId))">{{ row.displayName }}</button>
                  <small v-if="row.userNo">{{ row.userNo }}</small></td>
                <td>{{ row.overdue }}</td>
                <td :class="{ late: row.superOverdue > 0 }">{{ row.superOverdue }}</td>
                <td>{{ row.monthCompleted }}</td>
                <td>{{ row.unresolvedCount }}</td>
                <td>{{ row.openCount }}</td>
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
</style>
