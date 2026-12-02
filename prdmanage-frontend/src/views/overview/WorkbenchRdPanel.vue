<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import { overviewApi, type ActiveRdProject, type WorkbenchRd } from '../../api/overview'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import ListPager from '../../components/common/ListPager.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import type { EntityId } from '../../utils/decimalString'
import RdProjectDrawer from '../rd/RdProjectDrawer.vue'
import { projectTaskMetrics, projectTaskQuery, taskStatuses, type ProjectTaskMetric } from '../rd/presentation'
import IssueMonthlyChart from './IssueMonthlyChart.vue'
import { workbenchRdOwnerLink } from './navigation'
import WorkbenchOwnerPeriod from './WorkbenchOwnerPeriod.vue'
import { useWorkbenchProgress } from './useWorkbenchProgress'

const props = defineProps<{ refreshKey: number }>()
const route = useRoute()
const { state, changeSize, changeSort, result, loading, failure, sort, load } = useWorkbenchProgress(
  'workbench-rd', () => props.refreshKey, 'current', ['PLANNED_END_ASC', 'UPDATE_DESC'], overviewApi.workbenchRd,
)
const period = computed(() => {
  const mode = state.filters.period
  return mode === 'month' || mode === 'year' ? result.value?.periods[mode] : undefined
})
const columns = projectTaskMetrics.filter(metric => metric.key === 'taskCount'
  || metric.key === 'uncompletedCount' || metric.key === 'overdueCount')
const modes = [
  { value: 'current', label: '当前未完成' },
  { value: 'month', label: '当月' },
  { value: 'year', label: '当年' },
]
const drawerOpen = ref(false)
const selectedProjectId = ref<EntityId | null>(null)

function showProject(id: EntityId) {
  selectedProjectId.value = id
  drawerOpen.value = true
}

function projectLink(project: ActiveRdProject, metric: ProjectTaskMetric) {
  return { path: '/rd-projects/' + project.id, query: { ...projectTaskQuery(metric), from: route.fullPath } }
}

function ownerLink(owner: WorkbenchRd['currentByOwner'][number], overdue = false) {
  return workbenchRdOwnerLink({ ownerId: owner.userId, displayName: owner.displayName }, route.fullPath, overdue)
}

function completionRate(project: ActiveRdProject) {
  return project.taskCount ? Math.round(project.completedCount * 100 / project.taskCount) : 0
}
</script>

<template>
  <section class="surface overview-panel workbench-progress" aria-labelledby="workbench-rd-heading" :aria-busy="loading">
    <header class="overview-panel-header">
      <h2 id="workbench-rd-heading">研发项目与任务进度统计</h2>
      <span v-if="result" class="overview-date">{{ result.businessDate }}</span>
    </header>
    <LoadFeedback v-if="loading || failure" :loading="loading" :failure="failure" @retry="load" />
    <div v-if="result" class="workbench-content">
      <div class="workbench-stats rd-stats">
        <section class="trend-chart">
          <header class="workbench-section-heading">
            <h3>在研项目进度跟进</h3>
            <strong>{{ result.activeProjectCount }} 个</strong>
          </header>
          <div v-if="result.activeProjects.length" class="overview-table-scroll workbench-owners"
            role="region" aria-label="在研项目进度" tabindex="0">
            <table class="overview-table project-progress">
              <thead><tr><th scope="col" class="table-name">研发项目</th><th scope="col" class="table-name">负责人</th>
                <th scope="col">完成率</th>
                <th v-for="metric in columns" :key="metric.key" scope="col" class="progress-count">{{ metric.label }}</th></tr></thead>
              <tbody>
                <tr v-for="project in result.activeProjects" :key="project.id">
                  <td class="table-name"><button class="text-button" type="button" @click="showProject(project.id)">{{ project.name }}</button>
                    <small>{{ project.projectNo }}</small></td>
                  <td class="table-name"><span class="project-manager">{{ project.managerName ?? '—' }}</span></td>
                  <td><div class="completion-rate">
                    <progress :value="completionRate(project)" max="100" :aria-label="project.name + '完成率'" />
                    <span>{{ completionRate(project) }}%</span>
                  </div></td>
                  <td v-for="metric in columns" :key="metric.key" class="progress-count"
                    :class="{ late: metric.key === 'overdueCount' && project[metric.key] > 0 }">
                    <RouterLink v-if="project[metric.key] > 0" class="text-button" :to="projectLink(project, metric)">
                      {{ project[metric.key] }}</RouterLink>
                    <template v-else>{{ project[metric.key] }}</template>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
          <p v-else class="overview-empty">暂无在研项目</p>
        </section>
        <section class="trend-chart">
          <header class="workbench-section-heading">
            <h3>研发任务责任人跟进
              <strong>{{ period?.total ?? result.uncompletedTaskCount }} 条</strong>
            </h3>
            <div class="actions trend-modes" role="group" aria-label="研发任务统计期间">
              <button v-for="mode in modes" :key="mode.value" class="button" type="button"
                :aria-pressed="state.filters.period === mode.value" @click="state.filters.period = mode.value">
                {{ mode.label }}
              </button>
            </div>
          </header>
          <WorkbenchOwnerPeriod v-if="period" :rows="period.byOwner" label="期间研发任务责任人" />
          <div v-else-if="result.currentByOwner.length" class="overview-table-scroll workbench-owners"
            role="region" aria-label="当前未完成研发任务责任人" tabindex="0">
            <table class="overview-table owner-counts">
              <thead><tr><th scope="col" class="table-name">责任人</th><th scope="col">未完成</th><th scope="col">逾期</th></tr></thead>
              <tbody>
                <tr v-for="owner in result.currentByOwner" :key="owner.userId ?? 'unassigned'">
                  <td class="table-name"><RouterLink class="text-button" :to="ownerLink(owner)">{{ owner.displayName }}</RouterLink>
                    <small v-if="owner.userNo">{{ owner.userNo }}</small></td>
                  <td><RouterLink v-if="owner.uncompletedCount > 0" class="text-button" :to="ownerLink(owner)">{{ owner.uncompletedCount }}</RouterLink>
                    <template v-else>{{ owner.uncompletedCount }}</template></td>
                  <td :class="{ late: owner.overdueCount > 0 }">
                    <RouterLink v-if="owner.overdueCount > 0" class="text-button" :to="ownerLink(owner, true)">{{ owner.overdueCount }}</RouterLink>
                    <template v-else>{{ owner.overdueCount }}</template>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
          <p v-else class="overview-empty">暂无未完成研发任务</p>
        </section>
      </div>

      <IssueMonthlyChart :points="result.monthly" caption="近 12 个月研发任务数"
        mode-label="研发任务同比方式" empty-text="暂无研发任务同比数据" show-empty />

      <section class="trend-chart">
        <header class="workbench-section-heading">
          <h3>我负责的未完成研发任务</h3>
          <label class="actions">排序
            <select :value="sort" aria-label="研发任务排序" @change="changeSort(($event.target as HTMLSelectElement).value)">
              <option value="PLANNED_END_ASC">按预计完成日期升序</option>
              <option value="UPDATE_DESC">按最近更新倒序</option>
            </select>
          </label>
        </header>
        <div v-if="result.recent.items.length" class="overview-table-scroll">
          <table class="overview-table">
            <thead><tr><th scope="col" class="table-title">任务</th><th scope="col" class="table-name">研发项目</th>
              <th scope="col">状态</th><th scope="col">预计完成</th></tr></thead>
            <tbody>
              <tr v-for="task in result.recent.items" :key="task.id">
                <td class="table-title"><RouterLink :to="{ path: '/tasks/' + task.id, query: { from: route.fullPath } }">
                  {{ task.name }}</RouterLink><small>{{ task.taskNo }}</small></td>
                <td class="table-name"><button class="text-button" type="button" @click="showProject(task.projectId)">{{ task.projectName }}</button></td>
                <td><BusinessStatus :status="task.status" :labels="taskStatuses" /></td>
                <td class="table-date" :class="{ late: task.overdue }">{{ task.plannedEndDate ?? '—' }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="overview-empty">暂无我负责的未完成研发任务</p>
        <ListPager :total="result.recent.total" :page-num="result.recent.pageNum" :page-size="result.recent.pageSize"
          :disabled="loading" @page="state.pageNum = $event" @size="changeSize" />
      </section>
    </div>
    <RdProjectDrawer v-model="drawerOpen" :project-id="selectedProjectId" :from="route.fullPath" @changed="load" @removed="load" />
  </section>
</template>

<style scoped src="./overview.css"></style>
<style scoped src="./workbench-progress.css"></style>
<style scoped>
@media (min-width: 1051px) { .rd-stats { grid-template-columns: minmax(0, 3fr) minmax(0, 2fr); } }
.project-progress :is(th, td) { padding-inline: 10px; }
.project-progress .table-name:nth-child(2) { width: 110px; min-width: 90px; max-width: 150px; }
.project-manager { display: block; }
.completion-rate { display: flex; align-items: center; gap: 6px; white-space: nowrap; }
.completion-rate progress { width: 56px; accent-color: var(--accent); }
</style>
