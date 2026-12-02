<script setup lang="ts">
import { computed } from 'vue'
import type { Cockpit, ProjectFilter } from '../../api/overview'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { useSessionStore } from '../../stores/session'
import AlertTable from './AlertTable.vue'
import { presalesLink } from './navigation'

const props = defineProps<{ data?: Cockpit; project?: ProjectFilter; from: string; loading: boolean; failure: string }>()
const emit = defineEmits<{ alerts: [category?: string, objectType?: string, health?: string]; retry: [] }>()
const session = useSessionStore()
const hasDelivery = computed(() => props.data?.enabledSources.includes('INTEGRATION_TASK'))
const hasWarranty = computed(() => props.data?.enabledSources.includes('INTEGRATION_PROJECT'))
const loadSources = computed(() => hasDelivery.value ? ['rdTask', 'integrationTask'] as const : ['rdTask'] as const)
const loadLabels = { rdTask: '研发任务', integrationTask: '交付任务' }
const maxLoad = computed(() => Math.max(1, ...(props.data?.memberLoad.map(row => row.rdTask.total + row.integrationTask.total) ?? [])))
const maxBugs = computed(() => Math.max(1, ...(props.data?.bugsByModule.map(row => row.count) ?? [])))
function tasks(id: string, source: keyof typeof loadLabels, overdue: boolean) {
  const integration = source === 'integrationTask'
  const projectType = integration ? 'INTEGRATION_PROJECT' : 'RD_PROJECT'
  return { path: integration ? '/integration-tasks' : '/tasks', query: {
    mine: integration ? undefined : 'false', ownerId: id, status: 'IN_PROGRESS',
    projectId: props.project?.projectType === projectType ? props.project.projectId : undefined,
    plannedEndBefore: overdue ? props.data?.businessDate : undefined, from: props.from,
  } }
}
function issues(active: boolean, module?: string | null) {
  return { path: '/issues', query: {
    rdProjectId: props.project?.projectType === 'RD_PROJECT' ? props.project.projectId : undefined,
    integrationProjectId: props.project?.projectType === 'INTEGRATION_PROJECT' ? props.project.projectId : undefined,
    from: props.from,
    status: active ? ['UNASSIGNED', 'IN_PROGRESS', 'RESOLVED'] : 'UNASSIGNED',
    type: active ? 'BUG' : undefined, moduleItemId: active ? module ?? 'UNCLASSIFIED' : undefined } }
}
</script>

<template>
  <LoadFeedback :loading="loading" :failure="failure" @retry="emit('retry')">
    <template v-if="data">
      <section class="overview-cards" aria-label="管理指标">
        <button type="button" class="surface overview-card" @click="emit('alerts', 'OVERDUE', 'TASKS')">
          <span>逾期任务数</span><strong>{{ data.metrics.overdueTasks.rdTask + data.metrics.overdueTasks.integrationTask }}</strong>
          <small>研发 {{ data.metrics.overdueTasks.rdTask }}<template v-if="hasDelivery"> · 交付 {{ data.metrics.overdueTasks.integrationTask }}</template></small>
        </button>
        <RouterLink class="surface overview-card metric-link" :to="issues(false)">
          <span>待分派工单数</span><strong>{{ data.metrics.unassignedIssues.requirement + data.metrics.unassignedIssues.bug }}</strong>
          <small>需求 {{ data.metrics.unassignedIssues.requirement }} · Bug {{ data.metrics.unassignedIssues.bug }}</small>
        </RouterLink>
        <RouterLink v-if="session.user?.systemAdmin && data.metrics.presalesSupports" class="surface overview-card metric-link"
          :to="presalesLink(project, from)">
          <span>售前技术支持</span><strong>{{ data.metrics.presalesSupports.total }}</strong>
          <small>未完成 {{ data.metrics.presalesSupports.incomplete }}</small>
        </RouterLink>
        <button type="button" class="surface overview-card" @click="emit('alerts', 'ALL', undefined, 'AT_RISK')">
          <span>在研项目健康度</span><strong>{{ data.metrics.rdProjectHealth.healthy }} / {{ data.metrics.rdProjectHealth.total }}</strong>
          <small>健康 {{ data.metrics.rdProjectHealth.healthy }} · 关注 {{ data.metrics.rdProjectHealth.attention }} · 高风险 {{ data.metrics.rdProjectHealth.highRisk }}</small>
        </button>
        <button v-if="hasWarranty" type="button" class="surface overview-card" @click="emit('alerts', 'WARRANTY_90')">
          <span>90 天内质保到期</span><strong>{{ data.metrics.warranty90.projects }}</strong><small>{{ data.metrics.warranty90.devices }} 台设备</small>
        </button>
      </section>
      <section class="surface overview-panel">
        <header class="overview-panel-header">
          <h2>优先关注</h2><button type="button" class="text-button" @click="emit('alerts')">查看全部预警</button>
        </header>
        <AlertTable :rows="data.priorityAlerts" :from="from" :business-date="data.businessDate" />
      </section>
    </template>
  </LoadFeedback>
  <slot />
  <div v-if="data && !loading && !failure" class="charts">
    <section class="surface overview-panel">
      <header class="overview-panel-header"><h2>成员在办负荷</h2><span class="overview-date">执行中的任务</span></header>
      <ul v-if="data.memberLoad.length" class="chart-list">
        <li v-for="row in data.memberLoad" :key="row.ownerId" class="chart-row">
          <span>{{ row.displayName }}</span>
          <div class="tracks">
            <template v-for="source in loadSources" :key="source">
              <RouterLink v-if="row[source].total > row[source].overdue" class="segment" :class="source"
                :to="tasks(row.ownerId, source, false)"
                :style="{ width: (row[source].total - row[source].overdue) * 100 / maxLoad + '%' }"
                :title="'执行中' + loadLabels[source] + ' ' + row[source].total + ' 项'"
                :aria-label="row.displayName + ' 的执行中' + loadLabels[source]" />
              <RouterLink v-if="row[source].overdue" class="segment overdue" :class="source"
                :to="tasks(row.ownerId, source, true)" :style="{ width: row[source].overdue * 100 / maxLoad + '%' }"
                :title="'逾期执行中' + loadLabels[source] + ' ' + row[source].overdue + ' 项'"
                :aria-label="row.displayName + ' 的逾期执行中' + loadLabels[source]" />
            </template>
          </div>
          <span class="source-totals">
            <RouterLink v-for="source in loadSources.filter(key => row[key].total)" :key="source"
              :to="tasks(row.ownerId, source, false)">{{ loadLabels[source] }} {{ row[source].total }}</RouterLink>
          </span>
        </li>
      </ul>
      <p v-else class="overview-empty">暂无在办任务</p>
      <p v-if="data.memberLoad.length" class="legend"><span>● 研发</span><span v-if="hasDelivery" class="integrationTask">● 交付</span>
        <span class="late">▧ 已逾期</span></p>
    </section>
    <section class="surface overview-panel">
      <header class="overview-panel-header"><h2>产品模块活跃 Bug</h2><span class="overview-date">未关闭 Bug</span></header>
      <ul v-if="data.bugsByModule.length" class="chart-list">
        <li v-for="row in data.bugsByModule" :key="row.moduleItemId ?? 'unclassified'" class="chart-row">
          <RouterLink :to="issues(true, row.moduleItemId)">{{ row.moduleName }}</RouterLink>
          <div class="tracks"><RouterLink class="segment normal" :to="issues(true, row.moduleItemId)"
            :style="{ width: row.count * 100 / maxBugs + '%' }" :aria-label="row.moduleName + '活跃 Bug'" /></div>
          <span>{{ row.count }}</span>
        </li>
      </ul>
      <p v-else class="overview-empty">暂无活跃 Bug</p>
    </section>
  </div>
</template>
<style scoped src="./overview.css"></style>
<style scoped>
.metric-link { text-decoration: none; }
.metric-link:hover { border-color: var(--accent); }
.charts { display: grid; gap: 16px; grid-template-columns: repeat(2, minmax(0, 1fr)); margin-top: 16px; }
.chart-list { padding: 0 16px; margin: 0; list-style: none; }
.chart-row { display: grid; grid-template-columns: minmax(75px, 25%) minmax(0, 1fr) auto; align-items: center; gap: 10px; min-height: 33px; }
.tracks { display: flex; height: 11px; }
.segment { height: 100%; display: block; border-radius: 3px; background-color: var(--accent); }
.segment.integrationTask { background-color: var(--success); }
.segment.overdue { background-image: repeating-linear-gradient(135deg, transparent 0 3px, var(--danger) 3px 5px); }
.legend .integrationTask { color: var(--success); }
.legend { display: flex; gap: 12px; margin: 12px 16px; color: var(--accent); }
.source-totals { display: grid; font-size: 12px; }
@media(max-width: 960px) { .charts { grid-template-columns: 1fr; } }
</style>
