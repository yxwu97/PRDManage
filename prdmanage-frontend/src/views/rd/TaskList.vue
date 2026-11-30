<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { allPages, projectApi, taskApi, type Project, type Task, type TaskQuery } from '../../api/rd'
import { useListState } from '../../composables/useListState'
import { useBusinessList } from '../../composables/useBusinessList'
import ListFilters from '../../components/common/ListFilters.vue'
import BusinessResults from '../../components/common/BusinessResults.vue'
import BusinessSelect from '../../components/common/BusinessSelect.vue'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import ExportDialog from '../../components/common/ExportDialog.vue'
import PersonSelect from '../../components/common/PersonSelect.vue'
import OwnerLinks from '../../components/common/OwnerLinks.vue'
import PersonDetailDrawer from '../../components/common/PersonDetailDrawer.vue'
import { listDrillBack, useListReturn } from '../../composables/useListReturn'
import { dateFrom } from '../issue/presentation'
import TaskInfo from './TaskInfo.vue'
import { idFrom, listSorts, objectBackLabel, taskStatuses } from './presentation'

const route = useRoute()
const returningToList = useListReturn(path => path.startsWith('/tasks/'))
const drillBack = listDrillBack(route)
const params = ['mine', 'ownerId', 'ownerName', 'projectId', 'status', 'plannedEndBefore', 'packageId',
  'overdue', 'superOverdue', 'completedFrom', 'completedTo', 'from']
const queryText = (name: string) => typeof route.query[name] === 'string' ? route.query[name] as string : ''
const external = params.map(queryText)
const hasExternalFilters = external.some(Boolean)
const cacheKey = hasExternalFilters ? 'rd-tasks-' + JSON.stringify(external) : 'rd-tasks'
const ownerId = idFrom(route.query.ownerId) ?? ''
const ownerName = queryText('ownerName')
const ownerSeed = ownerId && ownerName ? { userId: ownerId, displayName: ownerName, userNo: '', departmentName: '' } : undefined
const { state, query, reset, changeSize, changeSort } = useListState(cacheKey, {
  q: '', mine: route.query.mine === 'false' ? 'false' : 'true',
  projectId: idFrom(route.query.projectId) ?? '', packageId: idFrom(route.query.packageId) ?? '',
  ownerId,
  status: typeof route.query.status === 'string' && route.query.status in taskStatuses ? route.query.status : '',
  plannedEndBefore: dateFrom(queryText('plannedEndBefore')),
  overdue: queryText('overdue') === 'true' ? 'true' : '',
  superOverdue: queryText('superOverdue') === 'true' ? 'true' : '',
  completedFrom: dateFrom(queryText('completedFrom')), completedTo: dateFrom(queryText('completedTo')),
}, { reset: hasExternalFilters && !returningToList })
const filters = computed<TaskQuery>(() => ({
  q: state.filters.q.trim() || undefined, mine: state.filters.mine === 'true',
  projectId: state.filters.projectId || undefined, packageId: state.filters.packageId || undefined,
  ownerId: state.filters.ownerId || undefined, status: (state.filters.status || undefined) as TaskQuery['status'],
  plannedEndBefore: state.filters.plannedEndBefore || undefined,
  overdue: state.filters.overdue === 'true', superOverdue: state.filters.superOverdue === 'true',
  completedFrom: state.filters.completedFrom || undefined, completedTo: state.filters.completedTo || undefined,
}))
const { rows, total, loading, failure, load } = useBusinessList(state, filters, taskApi.list)
const projects = ref<Project[]>([])
const selected = ref<Task>()
const drawerOpen = ref(false)
const exportOpen = ref(false)
const personDrawerOpen = ref(false)
const selectedPersonId = ref<string | null>(null)
function showPerson(id: string) {
  selectedPersonId.value = id
  personDrawerOpen.value = true
}
onMounted(async () => {
  projects.value = await allPages(params => projectApi.list(params)).catch(() => [])
})
function summary(row: Task) {
  selected.value = row
  drawerOpen.value = true
}
function detail(row: Task) {
  return { path: '/tasks/' + row.id, query: { from: route.fullPath } }
}
</script>
<template>
  <div v-if="drillBack" class="form-context">
    <RouterLink class="text-button" :to="drillBack">← {{ objectBackLabel(drillBack, '返回') }}</RouterLink>
  </div>
  <div class="actions page-actions">
    <RouterLink class="button primary" :to="{ path: '/tasks/new', query: { projectId: filters.projectId, from: route.fullPath } }">新建任务</RouterLink>
  </div>
  <ListFilters @query="query" @reset="reset">
    <label class="filter-field">任务名称或编号<input v-model="state.draft.q" placeholder="输入名称或编号" /></label>
    <label class="filter-field">范围<BusinessSelect v-model="state.draft.mine" :choices="{ true: '我的任务', false: '全部研发任务' }" /></label>
    <label class="filter-field">研发项目
      <select v-model="state.draft.projectId" @change="state.draft.packageId = ''">
        <option value="">全部项目</option><option v-for="project in projects" :key="project.id" :value="project.id">{{ project.name }}</option>
      </select>
    </label>
    <div class="filter-field"><label for="task-owner">责任人</label>
      <PersonSelect id="task-owner" include-inactive :seed="ownerSeed" :model-value="state.draft.ownerId || null" @update:model-value="state.draft.ownerId = $event || ''" />
    </div>
    <label class="filter-field">任务状态<BusinessSelect v-model="state.draft.status" :choices="taskStatuses" placeholder="全部状态" /></label>
    <label class="filter-field">预计完成早于<input type="date" v-model="state.draft.plannedEndBefore" /></label>
    <label class="filter-field">完成起始日<input v-model="state.draft.completedFrom" type="date" min="1000-01-01" max="9999-12-31" /></label>
    <label class="filter-field">完成截止日<input v-model="state.draft.completedTo" type="date" min="1000-01-01" max="9999-12-31" /></label>
    <label class="form-check"><input v-model="state.draft.overdue" type="checkbox" true-value="true" false-value="" />仅逾期</label>
    <label class="form-check"><input v-model="state.draft.superOverdue" type="checkbox" true-value="true" false-value="" />仅超级逾期</label>
  </ListFilters>
  <BusinessResults :title="state.filters.mine === 'true' ? '我的任务清单' : '研发任务清单'" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="loading" :failure="failure" @retry="load" @page="state.pageNum = $event" @size="changeSize">
    <template #actions>
      <label>排序 <BusinessSelect :model-value="state.sort" :choices="listSorts" @update:model-value="changeSort" /></label>
      <button class="button" type="button" @click="exportOpen = true">{{ filters.mine ? '导出' : '导出我的任务' }}</button>
    </template>
    <table>
      <thead><tr><th>任务编号</th><th class="table-name">任务名称</th><th class="table-name">研发项目</th><th class="table-name">任务包</th><th class="table-summary">责任人</th><th>状态</th><th>预计完成</th><th>操作</th></tr></thead>
      <tbody><tr v-for="row in rows" :key="row.id">
        <td class="mono">{{ row.taskNo }}</td><td class="table-name"><button class="text-button" type="button" @click="summary(row)">{{ row.name }}</button></td>
        <td class="table-name">{{ row.projectName }}</td><td class="table-name">{{ row.packageName || '—' }}</td><td class="table-summary"><OwnerLinks :owners="row.owners" @select="showPerson" /></td>
        <td><BusinessStatus :status="row.status" :labels="taskStatuses" :archived="row.archived" /></td>
        <td class="table-date" :class="{ required: row.overdue }">{{ row.plannedEndDate || '—' }}</td>
        <td><RouterLink class="text-button" :to="detail(row)">详情</RouterLink></td>
      </tr></tbody>
    </table>
  </BusinessResults>
  <DetailsDrawer v-model="drawerOpen" title="研发任务概览">
    <TaskInfo v-if="selected" :task="selected" />
    <template v-if="selected" #footer><RouterLink class="button primary" :to="detail(selected)">查看详情</RouterLink></template>
  </DetailsDrawer>
  <PersonDetailDrawer v-model="personDrawerOpen" :user-id="selectedPersonId" :from="route.fullPath" />
  <ExportDialog v-model="exportOpen" resource="tasks" :filters="{ ...filters, mine: true }"
    :sort="state.sort || undefined" :page-num="state.pageNum" :page-size="state.pageSize" />
</template>
