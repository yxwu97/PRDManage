<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { overviewApi, type WorkbenchPresales } from '../../api/overview'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import ListPager from '../../components/common/ListPager.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { presalesStatuses } from '../presales/presentation'
import IssueMonthlyChart from './IssueMonthlyChart.vue'
import { presalesLink } from './navigation'
import WorkbenchOwnerPeriod from './WorkbenchOwnerPeriod.vue'
import { useWorkbenchProgress } from './useWorkbenchProgress'

const props = defineProps<{ refreshKey: number }>()
const route = useRoute()
const { state, changeSize, changeSort, result, loading, failure, sort, load } = useWorkbenchProgress(
  'workbench-presales', () => props.refreshKey, 'month', ['PROPOSED_DESC', 'IMPORTANCE'], overviewApi.workbenchPresales,
)
const period = computed(() => result.value?.periods[state.filters.period === 'year' ? 'year' : 'month'])

function ownerLink(owner: WorkbenchPresales['currentByOwner'][number], overdue = false) {
  const location = presalesLink(undefined, route.fullPath, true, { ownerId: owner.userId, displayName: owner.displayName })
  return { ...location, query: { ...location.query, overdue: overdue ? 'true' : undefined } }
}
</script>

<template>
  <section class="surface overview-panel workbench-progress" aria-labelledby="workbench-presales-heading" :aria-busy="loading">
    <header class="overview-panel-header">
      <h2 id="workbench-presales-heading">售前技术支持统计</h2>
      <span v-if="result" class="overview-date">{{ result.businessDate }}</span>
    </header>
    <LoadFeedback v-if="loading || failure" :loading="loading" :failure="failure" @retry="load" />
    <div v-if="result" class="workbench-content">
      <div class="workbench-stats">
        <section class="trend-chart">
          <header class="workbench-section-heading">
            <h3>当前未关闭售前技术支持</h3>
            <strong>{{ result.openCount }} 条</strong>
          </header>
          <div v-if="result.currentByOwner.length" class="overview-table-scroll workbench-owners"
            role="region" aria-label="当前未关闭售前支持责任人" tabindex="0">
            <table class="overview-table owner-counts">
              <thead><tr><th scope="col" class="table-name">责任人</th><th scope="col">未关闭</th><th scope="col">逾期未关闭</th></tr></thead>
              <tbody>
                <tr v-for="owner in result.currentByOwner" :key="owner.userId ?? 'unassigned'">
                  <td class="table-name"><RouterLink class="text-button" :to="ownerLink(owner)">{{ owner.displayName }}</RouterLink>
                    <small v-if="owner.userNo">{{ owner.userNo }}</small></td>
                  <td><RouterLink v-if="owner.openCount > 0" class="text-button" :to="ownerLink(owner)">{{ owner.openCount }}</RouterLink>
                    <template v-else>{{ owner.openCount }}</template></td>
                  <td :class="{ late: owner.overdueCount > 0 }">
                    <RouterLink v-if="owner.overdueCount > 0" class="text-button" :to="ownerLink(owner, true)">{{ owner.overdueCount }}</RouterLink>
                    <template v-else>{{ owner.overdueCount }}</template></td>
                </tr>
              </tbody>
            </table>
          </div>
          <p v-else class="overview-empty">暂无未关闭售前支持</p>
        </section>
        <section v-if="period" class="trend-chart">
          <header class="workbench-section-heading">
            <h3>期间售前支持 <strong>{{ period.total }} 条</strong></h3>
            <div class="actions trend-modes" role="group" aria-label="售前支持统计期间">
              <button class="button" type="button" :aria-pressed="state.filters.period === 'month'"
                @click="state.filters.period = 'month'">当月</button>
              <button class="button" type="button" :aria-pressed="state.filters.period === 'year'"
                @click="state.filters.period = 'year'">当年</button>
            </div>
          </header>
          <WorkbenchOwnerPeriod :rows="period.byOwner" label="期间售前支持责任人" />
        </section>
      </div>

      <IssueMonthlyChart :points="result.monthly" caption="近 12 个月售前技术支持任务"
        mode-label="售前支持同比方式" empty-text="暂无售前支持同比数据" show-empty />

      <section class="trend-chart">
        <header class="workbench-section-heading">
          <h3>我负责的未关闭售前支持</h3>
          <label class="actions">排序
            <select :value="sort" aria-label="售前支持排序" @change="changeSort(($event.target as HTMLSelectElement).value)">
              <option value="PROPOSED_DESC">按提出日期倒序</option>
              <option value="IMPORTANCE">按重要程度排序</option>
            </select>
          </label>
        </header>
        <div v-if="result.recent.items.length" class="overview-table-scroll">
          <table class="overview-table">
            <thead><tr><th scope="col" class="table-title">售前支持</th><th scope="col">状态</th><th scope="col">提出日期</th>
              <th scope="col">预计完成</th><th scope="col">重要程度</th></tr></thead>
            <tbody>
              <tr v-for="support in result.recent.items" :key="support.id">
                <td class="table-title"><RouterLink :to="{ path: '/presales-supports/' + support.id, query: { from: route.fullPath } }">
                  {{ support.title }}</RouterLink><small>{{ support.supportNo }}</small></td>
                <td><BusinessStatus :status="support.status" :labels="presalesStatuses" /></td>
                <td class="table-date">{{ support.proposedOn }}</td>
                <td class="table-date" :class="{ late: support.expectedCompletionDate && support.expectedCompletionDate < result.businessDate }">
                  {{ support.expectedCompletionDate ?? '—' }}</td>
                <td>{{ support.importanceLabel ?? '—' }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="overview-empty">暂无我负责的未关闭售前支持</p>
        <ListPager :total="result.recent.total" :page-num="result.recent.pageNum" :page-size="result.recent.pageSize"
          :disabled="loading" @page="state.pageNum = $event" @size="changeSize" />
      </section>
    </div>
  </section>
</template>

<style scoped src="./overview.css"></style>
<style scoped src="./workbench-progress.css"></style>
