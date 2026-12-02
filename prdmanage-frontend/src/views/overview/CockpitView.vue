<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter, type LocationQueryRaw } from 'vue-router'
import { overviewApi, type AlertPeopleFilter, type Alerts, type Cockpit, type ProjectFilter, type ProjectOption } from '../../api/overview'
import ListPager from '../../components/common/ListPager.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError } from '../../composables/useFormFeedback'
import { PAGE_SIZES } from '../../composables/useListState'
import { useSessionStore } from '../../stores/session'
import { isDecimalString } from '../../utils/decimalString'
import { ApiError } from '../../utils/http'
import AlertTable from './AlertTable.vue'
import CockpitOverview from './CockpitOverview.vue'
import IssueCockpitPanel from './IssueCockpitPanel.vue'
import { categoryLabels } from './navigation'
import PresalesCockpitPanel from './PresalesCockpitPanel.vue'
import ProjectPicker from './ProjectPicker.vue'
import RdTaskCockpitPanel from './RdTaskCockpitPanel.vue'

const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const summary = ref<Cockpit>()
const alerts = ref<Alerts>()
const selectedProject = ref<ProjectOption | null>(null)
const loading = ref(false)
const failure = ref('')
const forbidden = ref(false)
const trendRefresh = ref(0)
let generation = 0
const projectId = computed(() => isDecimalString(route.query.projectId) ? route.query.projectId : '')
const project = computed<ProjectFilter | undefined>(() => projectId.value ? {
  projectType: route.query.projectType === 'INTEGRATION_PROJECT' ? 'INTEGRATION_PROJECT' : 'RD_PROJECT',
  projectId: projectId.value,
} : undefined)
const projectName = computed(() => {
  const key = selectedProject.value?.projectKey
  return key?.targetId === project.value?.projectId && key?.targetType === project.value?.projectType
    ? selectedProject.value?.name : undefined
})
const isAlerts = computed(() => route.query.view === 'alerts' || route.query.tab === 'alerts')
const date = computed(() => (isAlerts.value ? alerts.value : summary.value)?.businessDate)
const category = computed(() => typeof route.query.category === 'string' ? route.query.category : 'ALL')
const type = computed(() => typeof route.query.objectType === 'string' ? route.query.objectType : '')
const health = computed(() => route.query.health === 'AT_RISK' ? 'AT_RISK' : '')
const issueOnly = computed(() => type.value === 'ISSUE')
const ownerId = computed(() => isDecimalString(route.query.ownerId) && route.query.ownerId !== '0' ? route.query.ownerId : undefined)
const unassigned = computed(() => issueOnly.value && route.query.unassigned === 'true' && !ownerId.value)
const pageNum = computed(() => {
  const number = isDecimalString(route.query.pageNum) ? Number(route.query.pageNum) : 1
  return number > 0 && number <= 2_147_483_647 ? number : 1
})
const pageSize = computed(() => PAGE_SIZES.find(size => String(size) === route.query.pageSize) ?? 10)
const alertCards = computed(() => {
  if (!alerts.value) return []
  const { counts, enabledSources } = alerts.value
  const cards = [
    { key: 'ALL', label: '全部预警', count: counts.overdue + counts.dueThisWeek + counts.warranty90.projects },
    { key: 'OVERDUE', label: categoryLabels.OVERDUE, count: counts.overdue },
    { key: 'DUE_THIS_WEEK', label: categoryLabels.DUE_THIS_WEEK, count: counts.dueThisWeek },
  ]
  if (enabledSources.includes('INTEGRATION_PROJECT')) {
    cards.push({ key: 'WARRANTY_90', label: categoryLabels.WARRANTY_90, count: counts.warranty90.projects })
  }
  return cards
})

function exitForbidden() {
  generation++
  forbidden.value = true
  summary.value = undefined
  alerts.value = undefined
  void router.replace({ name: 'forbidden' })
}
function isCurrent(request: number) {
  return request === generation && route.name === 'cockpit'
}
async function load() {
  const request = ++generation
  loading.value = true
  failure.value = ''
  try {
    if (isAlerts.value) {
      const result = await overviewApi.alerts({ ...project.value, category: category.value, objectType: type.value || undefined,
        health: health.value || undefined, ownerId: ownerId.value, unassigned: unassigned.value || undefined,
        pageNum: pageNum.value, pageSize: pageSize.value })
      if (!isCurrent(request)) return
      const last = Math.max(1, Math.ceil(result.page.total / pageSize.value))
      if (pageNum.value > last) {
        alerts.value = undefined
        void changePage(last)
      } else alerts.value = result
    } else {
      const result = await overviewApi.cockpit(project.value)
      if (isCurrent(request)) summary.value = result
    }
  } catch (error) {
    if (!isCurrent(request)) return
    if (error instanceof ApiError && error.status === 403) exitForbidden()
    else if (error instanceof ApiError && error.status === 404 && projectId.value) removeInvalidProject()
    else failure.value = describeError(error)
  } finally {
    if (isCurrent(request)) loading.value = false
  }
}
watch(() => route.name === 'cockpit' ? route.fullPath : null, path => { if (path) void load() }, { immediate: true })
onBeforeUnmount(() => { generation++ })

function pickProject(item: ProjectOption | null) {
  selectedProject.value = item
  void replaceFilters({ projectType: item?.projectKey.targetType, projectId: item?.projectKey.targetId,
    ownerId: undefined, unassigned: undefined })
}
function removeInvalidProject() {
  if (projectId.value) pickProject(null)
}
function refresh() {
  trendRefresh.value++
  void load()
}
function chooseView(view: string) {
  void router.push({ query: { ...route.query, tab: undefined, view } })
}
function chooseAlerts(category = 'ALL', objectType?: string, health?: string, people?: AlertPeopleFilter) {
  void router.push({ query: { ...route.query, tab: undefined, view: 'alerts', category, objectType, health,
    ownerId: people?.ownerId, unassigned: people?.unassigned ? 'true' : undefined, pageNum: undefined } })
}
function showOverdueIssues(people?: AlertPeopleFilter) {
  chooseAlerts('OVERDUE', 'ISSUE', undefined, people)
}
function replaceFilters(query: LocationQueryRaw) {
  return router.replace({ query: { ...route.query, pageNum: undefined, ...query } })
}
function filterObject(value: string) {
  void replaceFilters({ objectType: value || undefined, unassigned: value === 'ISSUE' && unassigned.value ? 'true' : undefined,
    health: value === 'ISSUE' ? undefined : health.value || undefined })
}
function filterPeople(value: string) {
  void replaceFilters(value === 'unassigned' ? { ownerId: undefined, unassigned: 'true' }
    : { ownerId: value || undefined, unassigned: undefined })
}
function changePage(page: number) {
  return router.replace({ query: { ...route.query, pageNum: page === 1 ? undefined : String(page) } })
}
</script>

<template>
  <div class="actions page-actions">
    <span v-if="date" class="overview-date">{{ date }}</span>
    <ProjectPicker :project="project" :project-name="projectName" @select="pickProject" @forbidden="exitForbidden" />
    <button type="button" class="button" @click="refresh">刷新</button>
  </div>
  <nav class="actions cockpit-tabs" aria-label="驾驶舱页签">
    <button type="button" class="button" :aria-pressed="!isAlerts" :class="{ active: !isAlerts }" @click="chooseView('overview')">管理概览</button>
    <button type="button" class="button" :aria-pressed="isAlerts" :class="{ active: isAlerts }" @click="chooseView('alerts')">预警视图</button>
  </nav>
  <CockpitOverview v-if="!isAlerts && !forbidden" :data="summary" :project="project" :from="$route.fullPath" :loading="loading"
    :failure="failure" @alerts="chooseAlerts" @retry="load">
    <IssueCockpitPanel :project="project" :from="$route.fullPath" :refresh-key="trendRefresh"
      @alerts="showOverdueIssues" @forbidden="exitForbidden" @invalid-project="removeInvalidProject" />
    <RdTaskCockpitPanel v-if="session.can('RD_TASK', 'VIEW')" :project="project" :from="$route.fullPath" :refresh-key="trendRefresh"
      @forbidden="exitForbidden" @invalid-project="removeInvalidProject" />
    <PresalesCockpitPanel v-if="session.user?.systemAdmin" :project="project" :from="$route.fullPath" :refresh-key="trendRefresh"
      @forbidden="exitForbidden" @invalid-project="removeInvalidProject" />
  </CockpitOverview>
  <LoadFeedback v-else-if="!forbidden" :loading="loading" :failure="failure" @retry="load">
    <template v-if="alerts">
      <section class="overview-cards" aria-label="预警类别">
        <button v-for="card in alertCards" :key="card.key"
          class="surface overview-card" type="button" :aria-pressed="category === card.key" @click="replaceFilters({ category: card.key })">
          <span>{{ card.label }}</span><strong>{{ card.count }}</strong>
          <small v-if="card.key === 'WARRANTY_90'">{{ alerts.counts.warranty90.devices }} 台设备</small>
        </button>
      </section>
      <section class="surface overview-panel">
        <header class="overview-panel-header alert-header">
          <h2>预警明细<span v-if="alerts.counts.affectedProjects !== null"> · {{ alerts.counts.affectedProjects }} 个受影响项目</span></h2>
          <div class="actions alert-filters">
            <button v-if="health" type="button" class="button" @click="replaceFilters({ health: undefined })">清除健康度筛选</button>
            <select :value="type" aria-label="预警对象类型" @change="filterObject(($event.target as HTMLSelectElement).value)">
              <option value="">全部对象</option><option value="RD_PROJECT">研发项目</option>
              <option value="RD_TASK_PACKAGE">任务包</option><option value="RD_TASK">研发任务</option><option value="TASKS">全部任务</option>
              <option v-if="alerts.enabledSources.includes('INTEGRATION_PROJECT')" value="INTEGRATION_PROJECT">集成项目</option>
              <option v-if="alerts.enabledSources.includes('INTEGRATION_TASK')" value="INTEGRATION_TASK">交付任务</option>
              <option value="ISSUE">工单</option>
            </select>
            <select class="alert-owner-filter" :value="unassigned ? 'unassigned' : ownerId || ''" aria-label="预警负责人"
              @change="filterPeople(($event.target as HTMLSelectElement).value)">
              <option value="">全部负责人</option>
              <option v-if="issueOnly" value="unassigned">未分派</option>
              <option v-if="ownerId && !alerts.ownerOptions.some(owner => owner.userId === ownerId)" :value="ownerId">负责人 #{{ ownerId }}</option>
              <option v-for="owner in alerts.ownerOptions" :key="owner.userId" :value="owner.userId">
                {{ owner.displayName }} · {{ owner.userNo }}
              </option>
            </select>
          </div>
        </header>
        <AlertTable detailed :rows="alerts.page.items" :from="$route.fullPath" :business-date="alerts.businessDate" />
        <ListPager :total="alerts.page.total" :page-num="pageNum" :page-size="pageSize"
          @page="changePage" @size="replaceFilters({ pageSize: String($event) })" />
      </section>
    </template>
  </LoadFeedback>
</template>
<style scoped src="./overview.css"></style>
<style scoped>
.cockpit-tabs { margin-bottom: 16px; }
.alert-header { flex-wrap: wrap; }
.alert-filters { min-width: 0; max-width: 100%; justify-content: flex-end; }
.alert-owner-filter { width: min(230px, 100%); text-overflow: ellipsis; }
</style>
